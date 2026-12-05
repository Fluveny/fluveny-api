package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.account.StudentProfiles;
import com.fluveny.fluveny_backend.content.PublishedStructures;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * A leitura do painel do Aluno (história 2.5): XP total, Badges, Estágios n de total, Resultado
 * médio, o estado de cada Estágio, o ponto de retomada, a Atividade opcional de um Estágio
 * concluído (história 3.8) e a conclusão e a trava de cada Unidade (história 3.9), calculados a
 * cada leitura sobre a versão publicada de cada Unidade (AD-9). Reconcilia as conclusões de Estágio
 * e de Unidade antes de montar ({@link StageSequence}). Registro de Atividade fora da versão
 * publicada só conta no XP (FR-29).
 */
@Service
class StudentDashboards {

    private final PublishedStructures structures;

    private final ActivityResultStore results;

    private final StageSequence sequence;

    private final StudentProfiles profiles;

    private final BadgeStore badges;

    StudentDashboards(
            PublishedStructures structures,
            ActivityResultStore results,
            StageSequence sequence,
            StudentProfiles profiles,
            BadgeStore badges) {
        this.structures = structures;
        this.results = results;
        this.sequence = sequence;
        this.profiles = profiles;
        this.badges = badges;
    }

    StudentDashboard dashboard(String userId) {
        String name = this.profiles.get(userId).name();
        List<ActivityResult> all = this.results.findByUser(userId);
        long xpTotal = all.stream().mapToLong(ActivityResult::xpAwarded).sum();
        Map<String, UnitProgress> stored = this.sequence.storedByUnit(userId);
        Supplier<UUID> metricsId = this.sequence.metricsIdOf(userId);
        List<StudentDashboard.Unit> units = new ArrayList<>();
        // A trava entre Unidades (3.9): nulo enquanto não houve Unidade que pode concluir antes.
        Boolean previousCompleted = null;
        for (UnitStructure unit : this.structures.units()) {
            UnitProgress progress =
                    this.sequence.reconcile(
                            userId, unit, all, stored.get(unit.unitKey()), metricsId);
            boolean locked = previousCompleted != null && !previousCompleted;
            units.add(toUnit(unit, all, progress, locked));
            // A mesma regra da trava no servidor: só a Unidade que pode concluir trava a seguinte.
            if (StageSequence.canComplete(unit)) {
                previousCompleted = progress.completion() != null;
            }
        }
        // Depois da reconciliação: conta o Badge que ela acabou de conceder.
        int badgeCount = this.badges.findByUser(userId).size();
        return new StudentDashboard(name, xpTotal, badgeCount, units);
    }

    private static StudentDashboard.Unit toUnit(
            UnitStructure unit, List<ActivityResult> all, UnitProgress progress, boolean locked) {
        Set<String> recorded = StageSequence.recordedKeys(all, unit.unitKey());
        Map<String, UnitProgress.StageCompletion> completions = progress.stages();
        Set<String> published = StageSequence.publishedKeys(unit);
        List<StudentDashboard.Stage> stages = new ArrayList<>();
        StudentDashboard.Next next = null;
        // Na Unidade travada, nenhum Estágio é o atual: os não concluídos ficam LOCKED.
        boolean currentFound = locked;
        int completed = 0;
        for (UnitStructure.Stage stage : unit.stages()) {
            StudentDashboard.StageState state;
            StudentDashboard.Next optionalNext = null;
            if (completions.containsKey(stage.stageKey())) {
                state = StudentDashboard.StageState.COMPLETED;
                completed++;
                // História 3.8: Atividade nova num Estágio concluído é opcional; a conclusão fica.
                optionalNext = next(stage, recorded);
            } else if (!currentFound) {
                state = StudentDashboard.StageState.CURRENT;
                currentFound = true;
                next = next(stage, recorded);
            } else {
                state = StudentDashboard.StageState.LOCKED;
            }
            stages.add(
                    new StudentDashboard.Stage(
                            stage.stageKey(), stage.title(), state, optionalNext));
        }
        boolean started =
                all.stream()
                        .anyMatch(result ->
                                result.unitKey().equals(unit.unitKey())
                                        && published.contains(result.activityKey()));
        return new StudentDashboard.Unit(
                unit.unitKey(),
                unit.versionId(),
                unit.order(),
                unit.title(),
                unit.comingSoon(),
                progress.completion() != null,
                locked,
                started,
                completed,
                unit.stages().size(),
                average(all, unit.unitKey(), published),
                stages,
                next);
    }

    /** A primeira Atividade sem registro do Estágio; nula se não há (Estágio vazio). */
    private static StudentDashboard.Next next(UnitStructure.Stage stage, Set<String> recorded) {
        List<String> keys = stage.activityKeys();
        for (int i = 0; i < keys.size(); i++) {
            if (!recorded.contains(keys.get(i))) {
                return new StudentDashboard.Next(stage.stageKey(), keys.get(i), i + 1, keys.size());
            }
        }
        return null;
    }

    /**
     * A média arredondada dos {@code GRADED} da Unidade cujas {@code activityKey}s estão em {@code
     * published}; nula sem nenhum. A mesma do resumo do Estágio (2.7).
     */
    static Integer average(List<ActivityResult> all, String unitKey, Set<String> published) {
        long sum = 0;
        int count = 0;
        for (ActivityResult result : all) {
            if (result.unitKey().equals(unitKey)
                    && result.outcome() == Outcome.GRADED
                    && result.resultPct() != null
                    && published.contains(result.activityKey())) {
                sum += result.resultPct();
                count++;
            }
        }
        return (count == 0) ? null : (int) Math.round((double) sum / count);
    }
}
