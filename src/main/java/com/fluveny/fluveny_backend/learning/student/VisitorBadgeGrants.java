package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.ContentActivities;
import com.fluveny.fluveny_backend.content.PublishedStructures;
import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.learning.visitor.FirstAttempt;
import com.fluveny.fluveny_backend.learning.visitor.NewBadge;
import com.fluveny.fluveny_backend.learning.visitor.VisitorAttemptStore;
import com.fluveny.fluveny_backend.learning.visitor.VisitorBadgeEvaluator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Os Badges novos do Visitante (história 3.16): o mesmo {@link BadgeRules} do Aluno, sobre as
 * primeiras do aparelho em {@code visitor_attempts} (o mesmo dado que a {@link VisitorMigration}
 * converte em {@link ActivityResult}). Um Estágio conta como concluído quando as primeiras do
 * aparelho cobrem todas as {@code activityKey}s dele na versão publicada (a cobertura da história
 * 1.20). O {@code UNIT_COMPLETED} nunca vai ao Visitante. Nada é gravado.
 */
@Component
class VisitorBadgeGrants implements VisitorBadgeEvaluator {

    /** O {@code userId} de mentira dos registros convertidos: só a avaliação os vê. */
    private static final String VISITOR = "visitor";

    private final PublishedStructures structures;

    private final ContentActivities activities;

    private final VisitorAttemptStore attempts;

    VisitorBadgeGrants(
            PublishedStructures structures,
            ContentActivities activities,
            VisitorAttemptStore attempts) {
        this.structures = structures;
        this.activities = activities;
        this.attempts = attempts;
    }

    @Override
    public List<NewBadge> newBadges(UUID deviceId, String unitKey, String activityKey) {
        Optional<UnitStructure> found = this.structures.unit(unitKey);
        if (found.isEmpty()) {
            return List.of();
        }
        UnitStructure unit = found.get();
        List<UnitStructure.Badge> catalog =
                unit.badges().stream()
                        .filter(badge ->
                                !UnitStructure.Badge.UNIT_COMPLETED.equals(badge.ruleType()))
                        .toList();
        Set<String> published = StageSequence.publishedKeys(unit);
        if (catalog.isEmpty() || !published.contains(activityKey)) {
            return List.of();
        }
        List<ActivityResult> after =
                this.attempts.findByActivityKeys(deviceId, published).stream()
                        .map(first -> toResult(unit, first))
                        .toList();
        List<ActivityResult> before =
                after.stream().filter(result -> !result.activityKey().equals(activityKey)).toList();
        Map<String, Boolean> completedAfter = completions(unit, after);
        Map<String, Boolean> completedBefore = completions(unit, before);
        return catalog.stream()
                .filter(badge -> BadgeRules.satisfied(badge, unit, after, completedAfter))
                .filter(badge -> !BadgeRules.satisfied(badge, unit, before, completedBefore))
                .map(badge ->
                        new NewBadge(
                                badge.badgeKey(),
                                unit.unitKey(),
                                badge.name(),
                                badge.mediaKey(),
                                badge.criteria(),
                                RemoteMedia.pick(List.of(badge.mediaKey()), unit.remoteMedia())))
                .toList();
    }

    /**
     * A primeira do aparelho como registro do Aluno, como na {@link VisitorMigration}: o Tipo e o
     * Estágio são os da versão publicada (a {@code activityKey} é estável entre versões, AD-5).
     */
    private ActivityResult toResult(UnitStructure unit, FirstAttempt first) {
        ContentActivities.Found found = this.activities.find(unit.versionId(), first.activityKey());
        boolean graded = first.outcome() == Outcome.GRADED;
        return new ActivityResult(
                VISITOR,
                unit.unitKey(),
                first.activityKey(),
                found.stageKey(),
                first.versionId(),
                found.activity().type(),
                first.attemptId(),
                first.outcome(),
                graded ? first.resultPct() : null,
                graded ? first.xpAwarded() : 0,
                first.studyTimeMs(),
                first.extraHelp(),
                first.createdAt());
    }

    /** Os Estágios com Atividades da versão publicada que os registros cobrem. */
    private static Map<String, Boolean> completions(
            UnitStructure unit, List<ActivityResult> results) {
        Set<String> recorded =
                results.stream().map(ActivityResult::activityKey).collect(Collectors.toSet());
        Map<String, Boolean> completed = new HashMap<>();
        for (UnitStructure.Stage stage : unit.stages()) {
            if (!stage.activityKeys().isEmpty() && recorded.containsAll(stage.activityKeys())) {
                completed.put(stage.stageKey(), Boolean.TRUE);
            }
        }
        return completed;
    }
}
