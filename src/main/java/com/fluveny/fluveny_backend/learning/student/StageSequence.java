package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.account.StudentIdentities;
import com.fluveny.fluveny_backend.content.PublishedStructures;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.metrics.MetricsPublisher;
import com.fluveny.fluveny_backend.platform.events.TransientTransactions;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import io.sentry.Sentry;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A sequência de Estágios e Unidades do Aluno (histórias 2.5 e 3.9, AD-7, AD-9, FR-9): a
 * reconciliação das conclusões em {@code unit_progress}, o Badge em {@code badges} e a trava {@code
 * STAGE_LOCKED}, sempre sobre a versão publicada de cada Unidade.
 *
 * <p>Um Estágio conclui quando os registros do Aluno ({@code activity_results}, de qualquer versão
 * e {@code outcome}) cobrem todas as {@code activityKey}s dele na versão publicada. A conclusão é
 * conferida depois de cada primeira gravação, na leitura do painel e dos resumos e na trava; assim
 * um Estágio coberto porque uma versão nova removeu a Atividade pendente é gravado sem nova
 * Tentativa. Só quem gravou a conclusão publica o {@code STAGE_COMPLETED}; uma falha ao publicar
 * vai para o log e o Sentry e não desfaz a gravação.
 *
 * <p>A Unidade conclui (história 3.9) quando todos os Estágios com Atividades da versão publicada
 * estão concluídos e o catálogo dessa versão tem um Badge {@code UNIT_COMPLETED}; a Unidade "em
 * breve" nunca conclui. A conclusão (com as puladas) e o Badge são gravados juntos, numa transação
 * Mongo, uma vez e para sempre: uma versão nova não reabre nada. Só quem gravou publica o {@code
 * UNIT_COMPLETED}. Toda reconciliação de uma Unidade já concluída reaplica o Badge do catálogo
 * (insert que ignora duplicata), para que um Badge que faltou seja concedido no próximo acesso.
 *
 * <p>Os outros Badges do catálogo (história 3.15, {@link BadgeRules}) são reavaliados em toda
 * reconciliação: os cumpridos e ainda não ganhos são gravados em {@code badges} por inserts
 * idempotentes, e a primeira gravação de uma tentativa devolve os que ela concedeu ({@link
 * #afterFirstRecord}). Na migração do Visitante, entram na transação do cadastro (a conta é nova,
 * então não há Badge a esbarrar na chave única).
 */
@Component
class StageSequence {

    static final String STAGE_LOCKED = "STAGE_LOCKED";

    private static final Logger log = LoggerFactory.getLogger(StageSequence.class);

    private final PublishedStructures structures;

    private final ActivityResultStore results;

    private final UnitProgressStore progress;

    private final BadgeStore badges;

    private final StudentIdentities identities;

    private final MetricsPublisher metrics;

    private final Clock clock;

    private final TransactionTemplate transaction;

    StageSequence(
            PublishedStructures structures,
            ActivityResultStore results,
            UnitProgressStore progress,
            BadgeStore badges,
            StudentIdentities identities,
            MetricsPublisher metrics,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.structures = structures;
        this.results = results;
        this.progress = progress;
        this.badges = badges;
        this.identities = identities;
        this.metrics = metrics;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Recusa a escrita num Estágio bloqueado. Liberado: o primeiro da versão publicada se a Unidade
     * anterior (por {@code order}) com Estágios está concluída ou não existe (história 3.9), o
     * seguinte a um concluído ou um já concluído (a liberação nunca volta atrás). O Estágio é o da
     * Atividade na versão publicada, mesmo que o Aluno escreva numa versão antiga; só a Atividade
     * fora da versão publicada usa o {@code stageKey} da versão pedida. Estágio fora da versão
     * publicada (ou Unidade sem versão publicada) não trava.
     *
     * @param requestedStageKey o Estágio da Atividade na versão pedida
     * @throws ApiException {@code 409 STAGE_LOCKED}
     */
    void requireUnlocked(
            String userId, String unitKey, String activityKey, String requestedStageKey) {
        Optional<UnitStructure> found = this.structures.unit(unitKey);
        if (found.isEmpty()) {
            return;
        }
        UnitStructure unit = found.get();
        String stageKey =
                unit.stages().stream()
                        .filter(stage -> stage.activityKeys().contains(activityKey))
                        .map(UnitStructure.Stage::stageKey)
                        .findFirst()
                        .orElse(requestedStageKey);
        int index = indexOf(unit, stageKey);
        if (index < 0) {
            return;
        }
        Map<String, UnitProgress> stored = storedByUnit(userId);
        UnitProgress unitStored = stored.get(unitKey);
        if (unitStored != null && unitStored.stages().containsKey(stageKey)) {
            return;
        }
        // A trava entre Unidades vale para qualquer Estágio não concluído da Unidade (3.9).
        requirePreviousUnitCompleted(userId, unit, stored);
        if (index == 0) {
            return;
        }
        String previous = unit.stages().get(index - 1).stageKey();
        if (unitStored != null && unitStored.stages().containsKey(previous)) {
            return;
        }
        UnitProgress reconciled =
                reconcile(
                        userId,
                        unit,
                        this.results.findByUser(userId),
                        unitStored,
                        metricsIdOf(userId));
        if (reconciled.stages().containsKey(stageKey)
                || reconciled.stages().containsKey(previous)) {
            return;
        }
        throw new ApiException(
                HttpStatus.CONFLICT,
                STAGE_LOCKED,
                "Conclua o Estágio anterior para desbloquear este.");
    }

    /**
     * A trava entre Unidades (história 3.9): os Estágios não concluídos esperam a Unidade anterior.
     */
    private void requirePreviousUnitCompleted(
            String userId, UnitStructure unit, Map<String, UnitProgress> stored) {
        Optional<UnitStructure> previous = previousUnit(this.structures.units(), unit);
        if (previous.isEmpty()) {
            return;
        }
        UnitProgress previousStored = stored.get(previous.get().unitKey());
        if (previousStored != null && previousStored.completion() != null) {
            return;
        }
        UnitProgress reconciled =
                reconcile(
                        userId,
                        previous.get(),
                        this.results.findByUser(userId),
                        previousStored,
                        metricsIdOf(userId));
        if (reconciled.completion() != null) {
            return;
        }
        throw new ApiException(
                HttpStatus.CONFLICT,
                STAGE_LOCKED,
                "Conclua a Unidade anterior para desbloquear esta.");
    }

    /**
     * A Unidade publicada anterior a {@code unit} (por {@code order}) que pode concluir ({@link
     * #canComplete}), a que trava {@code unit} enquanto não for concluída; vazio se não há
     * (história 3.9). Unidade que nunca concluiria (sem Badge {@code UNIT_COMPLETED} no catálogo ou
     * sem Estágio com Atividades, como a "em breve") não trava a seguinte.
     *
     * @param units as Unidades publicadas, por {@code order}
     */
    static Optional<UnitStructure> previousUnit(List<UnitStructure> units, UnitStructure unit) {
        UnitStructure previous = null;
        for (UnitStructure candidate : units) {
            if (candidate.unitKey().equals(unit.unitKey())) {
                return Optional.ofNullable(previous);
            }
            if (canComplete(candidate)) {
                previous = candidate;
            }
        }
        return Optional.empty();
    }

    /**
     * Se a versão publicada da Unidade pode concluir: tem um Estágio com Atividades e o Badge
     * {@code UNIT_COMPLETED} no catálogo (história 3.9).
     */
    static boolean canComplete(UnitStructure unit) {
        return unit.unitCompletedBadge().isPresent()
                && unit.stages().stream().anyMatch(stage -> !stage.activityKeys().isEmpty());
    }

    /**
     * Depois de uma primeira gravação em {@code activity_results}: grava as conclusões que ela
     * completou e os Badges do catálogo que ela cumpriu (história 3.15). Uma falha vai para o log e
     * o Sentry e não muda a resposta; a leitura do painel reconcilia de novo.
     *
     * @return os Badges que esta chamada concedeu, na ordem do catálogo; vazio sem nenhum
     */
    List<EarnedBadge> afterFirstRecord(String userId, String unitKey, UUID metricsId) {
        try {
            Optional<UnitStructure> unit = this.structures.unit(unitKey);
            if (unit.isEmpty()) {
                return List.of();
            }
            return reconcileGranting(
                            userId,
                            unit.get(),
                            this.results.findByUser(userId),
                            storedByUnit(userId).get(unitKey),
                            () -> metricsId)
                    .granted();
        } catch (RuntimeException ex) {
            log.error("Falha ao conferir a conclusão do Estágio", ex);
            Sentry.captureException(ex);
            return List.of();
        }
    }

    /**
     * Grava as conclusões que faltam na versão publicada da Unidade, as de Estágio e a da Unidade
     * com o Badge, concede os Badges do catálogo que o Aluno cumpre (história 3.15) e devolve todas
     * as conclusões, as gravadas antes e as novas.
     *
     * @param all os registros do Aluno (de todas as Unidades)
     * @param stored as conclusões já gravadas da Unidade; nulo sem nenhuma
     * @param metricsId lido só se alguma conclusão for gravada; nulo grava sem publicar o {@code
     *     STAGE_COMPLETED} nem o {@code UNIT_COMPLETED} (a migração do Visitante)
     */
    UnitProgress reconcile(
            String userId,
            UnitStructure unit,
            List<ActivityResult> all,
            UnitProgress stored,
            Supplier<UUID> metricsId) {
        return reconcileGranting(userId, unit, all, stored, metricsId).progress();
    }

    /**
     * O resultado de {@link #reconcileGranting}.
     *
     * @param granted os Badges que esta chamada concedeu, na ordem do catálogo
     */
    record Reconciled(UnitProgress progress, List<EarnedBadge> granted) {}

    /** Como {@link #reconcile}, e devolve também os Badges que esta chamada concedeu. */
    Reconciled reconcileGranting(
            String userId,
            UnitStructure unit,
            List<ActivityResult> all,
            UnitProgress stored,
            Supplier<UUID> metricsId) {
        Set<String> recordedKeys = recordedKeys(all, unit.unitKey());
        Map<String, UnitProgress.StageCompletion> completions =
                new LinkedHashMap<>((stored == null) ? Map.of() : stored.stages());
        for (UnitStructure.Stage stage : unit.stages()) {
            if (completions.containsKey(stage.stageKey())
                    || stage.activityKeys().isEmpty()
                    || !recordedKeys.containsAll(stage.activityKeys())) {
                continue;
            }
            Instant now = now();
            if (this.progress.completeStage(
                            userId, unit.unitKey(), stage.stageKey(), unit.versionId(), now)
                    && metricsId != null) {
                publishStageCompleted(metricsId, unit, stage.stageKey());
            }
            completions.put(
                    stage.stageKey(), new UnitProgress.StageCompletion(unit.versionId(), now));
        }
        UnitProgress.UnitCompletion completion = (stored == null) ? null : stored.completion();
        List<EarnedBadge> granted = new ArrayList<>();
        if (completion != null) {
            reapplyBadge(userId, unit, completion);
        } else if (covers(unit, completions)) {
            completion = completeUnit(userId, unit, all, metricsId, granted);
        }
        grantCatalog(userId, unit, all, completions, granted);
        List<String> order = unit.badges().stream().map(UnitStructure.Badge::badgeKey).toList();
        granted.sort(Comparator.comparingInt(badge -> order.indexOf(badge.badgeKey())));
        return new Reconciled(
                new UnitProgress(userId, unit.unitKey(), completions, completion),
                List.copyOf(granted));
    }

    /**
     * Concede os Badges do catálogo da versão publicada que o Aluno cumpre e ainda não tem, menos o
     * {@code UNIT_COMPLETED}, que vem com a conclusão (história 3.15, AD-9). Lê antes: sem escrita
     * no caso comum. Cada Badge é um insert que ignora duplicata, então reavaliar é idempotente e
     * duas requisições ao mesmo tempo concedem uma vez só (só a que gravou o devolve). Dentro de
     * uma transação que já existe (a migração do Visitante, no cadastro), junta-se a ela e uma
     * falha sobe; fora, uma falha vai para o log e o Sentry, e a próxima reconciliação concede.
     */
    private void grantCatalog(
            String userId,
            UnitStructure unit,
            List<ActivityResult> all,
            Map<String, UnitProgress.StageCompletion> completions,
            List<EarnedBadge> granted) {
        List<UnitStructure.Badge> catalog =
                unit.badges().stream()
                        .filter(badge ->
                                !UnitStructure.Badge.UNIT_COMPLETED.equals(badge.ruleType()))
                        .toList();
        if (catalog.isEmpty()) {
            return;
        }
        // A avaliação é pura: só lê badges se alguma regra é cumprida.
        List<UnitStructure.Badge> met =
                catalog.stream()
                        .filter(badge -> BadgeRules.satisfied(badge, unit, all, completions))
                        .toList();
        if (met.isEmpty()) {
            return;
        }
        boolean inTransaction = TransactionSynchronizationManager.isActualTransactionActive();
        try {
            Set<String> earned =
                    this.badges.findByUser(userId).stream()
                            .map(EarnedBadge::badgeKey)
                            .collect(Collectors.toSet());
            for (UnitStructure.Badge badge : met) {
                if (earned.contains(badge.badgeKey())) {
                    continue;
                }
                EarnedBadge award = earned(userId, unit, badge, unit.versionId(), now(), 0);
                if (this.badges.insertIfAbsent(award)) {
                    granted.add(award);
                }
            }
        } catch (RuntimeException ex) {
            if (inTransaction) {
                throw ex;
            }
            log.error("Falha ao conceder os Badges do catálogo", ex);
            Sentry.captureException(ex);
        }
    }

    /**
     * Se os Estágios concluídos cobrem a Unidade: todos os Estágios com Atividades da versão
     * publicada, e ao menos um. A Unidade "em breve" nunca é coberta.
     */
    private static boolean covers(
            UnitStructure unit, Map<String, UnitProgress.StageCompletion> completions) {
        boolean any = false;
        for (UnitStructure.Stage stage : unit.stages()) {
            if (stage.activityKeys().isEmpty()) {
                continue;
            }
            if (!completions.containsKey(stage.stageKey())) {
                return false;
            }
            any = true;
        }
        return any;
    }

    /**
     * Grava a conclusão da Unidade e o Badge {@code UNIT_COMPLETED} do catálogo, juntos numa
     * transação, e publica o {@code UNIT_COMPLETED} se esta chamada gravou. Sem o Badge no
     * catálogo, nada (a versão de antes da Unit 1 completa não conclui a Unidade). Dentro de uma
     * transação que já existe (a migração do Visitante, no cadastro), junta-se a ela e uma falha
     * sobe; fora, refaz nos erros transitórios (a corrida de duas conclusões) e uma falha vai para
     * o log e o Sentry, e a próxima reconciliação tenta de novo.
     *
     * @return a conclusão gravada, por esta chamada ou por outra; nula se não há
     */
    private UnitProgress.UnitCompletion completeUnit(
            String userId,
            UnitStructure unit,
            List<ActivityResult> all,
            Supplier<UUID> metricsId,
            List<EarnedBadge> granted) {
        Optional<UnitStructure.Badge> badge = unit.unitCompletedBadge();
        if (badge.isEmpty()) {
            return null;
        }
        UnitProgress.UnitCompletion completion =
                new UnitProgress.UnitCompletion(unit.versionId(), now(), skippedCount(all, unit));
        EarnedBadge earned =
                earned(
                        userId,
                        unit,
                        badge.get(),
                        completion.versionId(),
                        completion.completedAt(),
                        completion.skippedCount());
        boolean wrote;
        AtomicBoolean badgeInserted = new AtomicBoolean();
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            wrote = writeCompletion(userId, unit, completion, earned, badgeInserted);
        } else {
            try {
                wrote =
                        TransientTransactions.run(
                                "Conclusão da Unidade",
                                () ->
                                        Boolean.TRUE.equals(
                                                this.transaction.execute(status ->
                                                        writeCompletion(
                                                                userId,
                                                                unit,
                                                                completion,
                                                                earned,
                                                                badgeInserted))));
            } catch (RuntimeException ex) {
                log.error("Falha ao gravar a conclusão da Unidade", ex);
                Sentry.captureException(ex);
                return storedCompletion(userId, unit.unitKey());
            }
        }
        if (!wrote) {
            // Outra requisição gravou antes (com o Badge, na transação dela): vale a dela.
            return storedCompletion(userId, unit.unitKey());
        }
        if (badgeInserted.get()) {
            // Só anuncia o Badge que esta conclusão gravou (não um já ganho).
            granted.add(earned);
        }
        if (metricsId != null) {
            publishUnitCompleted(metricsId);
        }
        return completion;
    }

    private boolean writeCompletion(
            String userId,
            UnitStructure unit,
            UnitProgress.UnitCompletion completion,
            EarnedBadge earned,
            AtomicBoolean badgeInserted) {
        if (!this.progress.completeUnit(
                userId,
                unit.unitKey(),
                completion.versionId(),
                completion.completedAt(),
                completion.skippedCount())) {
            return false;
        }
        badgeInserted.set(this.badges.insertIfAbsent(earned));
        return true;
    }

    /**
     * Reaplica o Badge {@code UNIT_COMPLETED} do catálogo da versão publicada numa Unidade já
     * concluída, só se o Aluno não tem o Badge de conclusão da Unidade (lê antes; sem escrita no
     * caso comum, e um {@code badgeKey} trocado numa versão nova não concede um segundo; os outros
     * Badges da Unidade, da 3.15, não contam). Uma falha vai para o log e o Sentry.
     */
    private void reapplyBadge(
            String userId, UnitStructure unit, UnitProgress.UnitCompletion completion) {
        Optional<UnitStructure.Badge> badge = unit.unitCompletedBadge();
        if (badge.isEmpty()) {
            return;
        }
        try {
            boolean earned =
                    this.badges.findByUser(userId).stream()
                            .anyMatch(stored ->
                                    stored.unitKey().equals(unit.unitKey())
                                            && stored.unitCompleted());
            if (earned) {
                return;
            }
            this.badges.insertIfAbsent(
                    earned(
                            userId,
                            unit,
                            badge.get(),
                            completion.versionId(),
                            now(),
                            completion.skippedCount()));
        } catch (RuntimeException ex) {
            log.error("Falha ao reaplicar o Badge da Unidade", ex);
            Sentry.captureException(ex);
        }
    }

    private static EarnedBadge earned(
            String userId,
            UnitStructure unit,
            UnitStructure.Badge badge,
            String versionId,
            Instant earnedAt,
            int skippedCount) {
        return new EarnedBadge(
                userId,
                badge.badgeKey(),
                unit.unitKey(),
                versionId,
                badge.name(),
                badge.mediaKey(),
                badge.criteria(),
                earnedAt,
                skippedCount,
                badge.ruleType());
    }

    private UnitProgress.UnitCompletion storedCompletion(String userId, String unitKey) {
        UnitProgress stored = storedByUnit(userId).get(unitKey);
        return (stored == null) ? null : stored.completion();
    }

    /** As Atividades {@code SKIPPED} do Aluno na Unidade, contadas só as da versão publicada. */
    static int skippedCount(List<ActivityResult> all, UnitStructure unit) {
        Set<String> published = publishedKeys(unit);
        int skipped = 0;
        for (ActivityResult result : all) {
            if (result.unitKey().equals(unit.unitKey())
                    && result.outcome() == Outcome.SKIPPED
                    && published.contains(result.activityKey())) {
                skipped++;
            }
        }
        return skipped;
    }

    /** As {@code activityKey}s de todos os Estágios da versão publicada. */
    static Set<String> publishedKeys(UnitStructure unit) {
        Set<String> published = new HashSet<>();
        unit.stages().forEach(stage -> published.addAll(stage.activityKeys()));
        return published;
    }

    /**
     * Na migração do Visitante (história 2.6), dentro da transação do cadastro: grava as conclusões
     * que os registros migrados cobrem na versão publicada, sem publicar o {@code STAGE_COMPLETED}
     * nem o {@code UNIT_COMPLETED} (o Estágio já foi contado pelo {@code deviceId}, e o {@code
     * occurredAt} seria falso). Uma falha lança e desfaz a transação.
     */
    void recordMigratedCompletions(String userId, Set<String> unitKeys) {
        List<ActivityResult> recorded = this.results.findByUser(userId);
        Map<String, UnitProgress> stored = storedByUnit(userId);
        for (String unitKey : unitKeys) {
            Optional<UnitStructure> unit = this.structures.unit(unitKey);
            if (unit.isPresent()) {
                reconcile(userId, unit.get(), recorded, stored.get(unitKey), null);
            }
        }
    }

    /** As conclusões gravadas do Aluno, por {@code unitKey}. */
    Map<String, UnitProgress> storedByUnit(String userId) {
        return this.progress.findByUser(userId).stream()
                .collect(Collectors.toMap(UnitProgress::unitKey, unit -> unit));
    }

    /** O {@code metricsId} da conta, lido uma vez e só quando pedido. */
    Supplier<UUID> metricsIdOf(String userId) {
        return new Supplier<>() {
            private UUID metricsId;

            @Override
            public UUID get() {
                if (this.metricsId == null) {
                    this.metricsId = StageSequence.this.identities.get(userId).metricsId();
                }
                return this.metricsId;
            }
        };
    }

    static Set<String> recordedKeys(List<ActivityResult> results, String unitKey) {
        return results.stream()
                .filter(result -> result.unitKey().equals(unitKey))
                .map(ActivityResult::activityKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    private Instant now() {
        return this.clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static int indexOf(UnitStructure unit, String stageKey) {
        List<UnitStructure.Stage> stages = unit.stages();
        for (int i = 0; i < stages.size(); i++) {
            if (stages.get(i).stageKey().equals(stageKey)) {
                return i;
            }
        }
        return -1;
    }

    private void publishStageCompleted(
            Supplier<UUID> metricsId, UnitStructure unit, String stageKey) {
        try {
            this.metrics.studentStageCompleted(
                    metricsId.get(), unit.unitKey(), unit.versionId(), stageKey);
        } catch (RuntimeException ex) {
            log.error("Falha ao publicar STAGE_COMPLETED do Aluno", ex);
            Sentry.captureException(ex);
        }
    }

    private void publishUnitCompleted(Supplier<UUID> metricsId) {
        try {
            this.metrics.studentUnitCompleted(metricsId.get());
        } catch (RuntimeException ex) {
            log.error("Falha ao publicar UNIT_COMPLETED do Aluno", ex);
            Sentry.captureException(ex);
        }
    }
}
