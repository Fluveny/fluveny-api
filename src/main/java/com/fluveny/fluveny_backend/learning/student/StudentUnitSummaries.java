package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.PublishedStructures;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
                badgeOf(userId, unit).map(StudentBadge::of).orElse(null));
    }

    /** Os Badges do Aluno, pela ordem da concessão. */
    StudentBadges badges(String userId) {
        return new StudentBadges(
                this.badges.findByUser(userId).stream().map(StudentBadge::of).toList());
    }

    /**
     * O Badge da conclusão da Unidade: o do {@code badgeKey} {@code UNIT_COMPLETED} do catálogo
     * publicado, ou, se o catálogo mudou, o primeiro Badge do Aluno nessa Unidade.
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
                .or(() -> earned.stream().findFirst());
    }
}
