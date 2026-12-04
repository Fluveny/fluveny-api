package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * O avaliador puro das regras do catálogo de Badges (AD-9, história 3.15), menos {@code
 * UNIT_COMPLETED}, que nasce junto da conclusão da Unidade ({@link StageSequence}).
 *
 * <p>Só contam os registros da Unidade cujas {@code activityKey}s estão na versão publicada, e cada
 * registro é a primeira tentativa do Aluno na Atividade (refazer nunca grava, AD-9). Acerto é
 * {@code resultPct} 100 numa Atividade {@code GRADED}: o mesmo número que o Resultado mostra. Uma
 * Atividade {@code SKIPPED} não conta como Fala respondida nem como Acerto, e quebra o Estágio sem
 * Erro. Nada aqui premia tempo, velocidade ou dias seguidos (FR-35).
 */
final class BadgeRules {

    /** O Resultado do Acerto. */
    static final int CORRECT_PCT = 100;

    private BadgeRules() {}

    /**
     * Se o Aluno cumpre a regra do Badge.
     *
     * @param all os registros do Aluno (de todas as Unidades)
     * @param completions as conclusões de Estágio do Aluno na Unidade, por {@code stageKey}
     */
    static boolean satisfied(
            UnitStructure.Badge badge,
            UnitStructure unit,
            List<ActivityResult> all,
            Map<String, ?> completions) {
        return switch (badge.ruleType()) {
            case UnitStructure.Badge.STAGE_COMPLETED ->
                    badge.stageKey() != null
                            && stage(unit, badge.stageKey()) != null
                            && completions.containsKey(badge.stageKey());
            case UnitStructure.Badge.STAGE_WITHOUT_FIRST_TRY_ERROR ->
                    unit.stages().stream()
                            .filter(stage ->
                                    badge.stageKey() == null
                                            || stage.stageKey().equals(badge.stageKey()))
                            .anyMatch(stage -> flawless(stage, unit.unitKey(), all, completions));
            case UnitStructure.Badge.FIRST_TRY_CORRECT_COUNT ->
                    reaches(badge, count(unit, all, BadgeRules::correct));
            case UnitStructure.Badge.SPEECH_ANSWERED_COUNT ->
                    reaches(badge, count(unit, all, BadgeRules::speechAnswered));
            case UnitStructure.Badge.EXTRA_HELP_COUNT ->
                    reaches(badge, count(unit, all, ActivityResult::extraHelp));
            // UNIT_COMPLETED é da conclusão; tipo fora da lista fechada nunca concede.
            default -> false;
        };
    }

    private static boolean reaches(UnitStructure.Badge badge, long count) {
        return badge.n() != null && count >= badge.n();
    }

    private static long count(
            UnitStructure unit, List<ActivityResult> all, Predicate<ActivityResult> counted) {
        Set<String> published = StageSequence.publishedKeys(unit);
        return all.stream()
                .filter(result -> result.unitKey().equals(unit.unitKey()))
                .filter(result -> published.contains(result.activityKey()))
                .filter(counted)
                .count();
    }

    /**
     * O Estágio concluído, com ao menos uma Atividade corrigida, todas as corrigidas com Acerto e
     * nenhuma pulada, contadas só as Atividades do Estágio na versão publicada.
     */
    private static boolean flawless(
            UnitStructure.Stage stage,
            String unitKey,
            List<ActivityResult> all,
            Map<String, ?> completions) {
        if (!completions.containsKey(stage.stageKey())) {
            return false;
        }
        boolean graded = false;
        for (ActivityResult result : all) {
            if (!result.unitKey().equals(unitKey)
                    || !stage.activityKeys().contains(result.activityKey())) {
                continue;
            }
            if (result.outcome() == Outcome.SKIPPED
                    || (result.outcome() == Outcome.GRADED && !correct(result))) {
                return false;
            }
            graded |= result.outcome() == Outcome.GRADED;
        }
        return graded;
    }

    static boolean correct(ActivityResult result) {
        return result.outcome() == Outcome.GRADED
                && Objects.equals(result.resultPct(), CORRECT_PCT);
    }

    private static boolean speechAnswered(ActivityResult result) {
        return result.outcome() == Outcome.GRADED
                && SpeechActivity.TYPE.equals(result.activityType());
    }

    private static UnitStructure.Stage stage(UnitStructure unit, String stageKey) {
        return unit.stages().stream()
                .filter(stage -> stage.stageKey().equals(stageKey))
                .findFirst()
                .orElse(null);
    }
}
