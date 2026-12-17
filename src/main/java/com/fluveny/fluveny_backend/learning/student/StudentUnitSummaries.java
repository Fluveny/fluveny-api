package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.PublishedStructures;
import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * O resumo da Unidade concluída e os Badges do Aluno (história 3.9, AD-9, FR-12). O resumo soma os
 * registros cujas {@code activityKey}s estão na versão publicada, gravados em qualquer versão, como
 * o resumo do Estágio (2.7); as puladas são as gravadas na conclusão. Reconcilia as conclusões da
 * Unidade como o painel ({@link StageSequence}), então um Badge que faltou é concedido aqui.
 */
@Service
class StudentUnitSummaries {

    static final String UNIT_NOT_COMPLETED = "UNIT_NOT_COMPLETED";

    private final PublishedStructures structures;

    private final ActivityResultStore results;

    private final StageSequence sequence;

    private final BadgeStore badges;

    StudentUnitSummaries(
            PublishedStructures structures,
            ActivityResultStore results,
            StageSequence sequence,
            BadgeStore badges) {
        this.structures = structures;
        this.results = results;
        this.sequence = sequence;
        this.badges = badges;
    }

    StudentUnitSummary summary(String userId, String unitKey) {
        UnitStructure unit =
                this.structures
                        .unit(unitKey)
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        "NOT_FOUND",
                                        "A Unidade não existe na versão publicada."));
        List<ActivityResult> all = this.results.findByUser(userId);
        UnitProgress.UnitCompletion completion =
                this.sequence
                        .reconcile(
                                userId,
                                unit,
                                all,
                                this.sequence.storedByUnit(userId).get(unitKey),
                                this.sequence.metricsIdOf(userId))
                        .completion();
        if (completion == null) {
            throw new ApiException(
                    HttpStatus.CONFLICT, UNIT_NOT_COMPLETED, "A Unidade ainda não foi concluída.");
        }
        Optional<StudentBadge> badge = badgeOf(userId, unit).map(StudentBadge::of);
        Set<String> keys = StageSequence.publishedKeys(unit);
        long xp = 0;
        long studyTime = 0;
        for (ActivityResult result : all) {
            if (result.unitKey().equals(unitKey) && keys.contains(result.activityKey())) {
                xp += result.xpAwarded();
                studyTime += result.studyTimeMs();
            }
        }
        return new StudentUnitSummary(
                unitKey,
                completion.versionId(),
                completion.completedAt(),
                xp,
                StudentDashboards.average(all, unitKey, keys),
                completion.skippedCount(),
                studyTime,
                badge.orElse(null),
                RemoteMedia.pick(
                        badge.map(StudentBadge::mediaKey).stream().toList(), unit.remoteMedia()));
    }

    /**
     * Os Badges do Aluno e o catálogo com o estado de cada um (histórias 3.9 e 3.15). Reconcilia
     * antes as Unidades publicadas, como o painel, então um Badge que faltou é concedido aqui.
     */
    StudentBadges badges(String userId) {
        List<ActivityResult> all = this.results.findByUser(userId);
        Map<String, UnitProgress> stored = this.sequence.storedByUnit(userId);
        Supplier<UUID> metricsId = this.sequence.metricsIdOf(userId);
        List<UnitStructure> units = this.structures.units();
        for (UnitStructure unit : units) {
            this.sequence.reconcile(userId, unit, all, stored.get(unit.unitKey()), metricsId);
        }
        List<EarnedBadge> earned = this.badges.findByUser(userId);
        Map<String, EarnedBadge> byKey = new HashMap<>();
        earned.forEach(badge -> byKey.putIfAbsent(badge.badgeKey(), badge));
        List<BadgeCatalogEntry> catalog = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        for (UnitStructure unit : units) {
            for (UnitStructure.Badge badge : unit.badges()) {
                if (!listed.add(badge.badgeKey())) {
                    continue;
                }
                EarnedBadge won = byKey.get(badge.badgeKey());
                catalog.add(
                        new BadgeCatalogEntry(
                                badge.badgeKey(),
                                unit.unitKey(),
                                badge.name(),
                                badge.mediaKey(),
                                badge.criteria(),
                                won != null,
                                (won == null) ? null : won.earnedAt()));
            }
        }
        // Um Badge ganho que saiu do catálogo continua com quem o ganhou (AD-9).
        for (EarnedBadge won : earned) {
            if (listed.add(won.badgeKey())) {
                catalog.add(
                        new BadgeCatalogEntry(
                                won.badgeKey(),
                                won.unitKey(),
                                won.name(),
                                won.mediaKey(),
                                won.criteria(),
                                true,
                                won.earnedAt()));
            }
        }
        // A arte de cada Badge vem da Unidade dele, da versão mais recente para a mais antiga.
        Map<String, Map<String, RemoteMedia>> byUnit = new HashMap<>();
        Map<String, RemoteMedia> media = new TreeMap<>();
        BiConsumer<String, String> resolve =
                (unitKey, mediaKey) -> {
                    RemoteMedia found =
                            byUnit.computeIfAbsent(unitKey, this.structures::remoteMedia)
                                    .get(mediaKey);
                    if (found != null) {
                        media.putIfAbsent(mediaKey, found);
                    }
                };
        earned.forEach(badge -> resolve.accept(badge.unitKey(), badge.mediaKey()));
        catalog.forEach(entry -> resolve.accept(entry.unitKey(), entry.mediaKey()));
        return new StudentBadges(earned.stream().map(StudentBadge::of).toList(), catalog, media);
    }

    /**
     * O Badge da conclusão da Unidade: o do {@code badgeKey} {@code UNIT_COMPLETED} do catálogo
     * publicado, ou, se o catálogo mudou, o Badge de conclusão que o Aluno ganhou nessa Unidade (os
     * outros Badges da Unidade, da 3.15, não contam).
     */
    private Optional<EarnedBadge> badgeOf(String userId, UnitStructure unit) {
        List<EarnedBadge> earned =
                this.badges.findByUser(userId).stream()
                        .filter(badge -> badge.unitKey().equals(unit.unitKey()))
                        .toList();
        Optional<String> catalogKey = unit.unitCompletedBadge().map(UnitStructure.Badge::badgeKey);
        return earned.stream()
                .filter(badge ->
                        catalogKey.isPresent() && badge.badgeKey().equals(catalogKey.get()))
                .findFirst()
                .or(() -> earned.stream().filter(EarnedBadge::unitCompleted).findFirst());
    }
}
