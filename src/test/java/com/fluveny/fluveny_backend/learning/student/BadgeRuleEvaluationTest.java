package com.fluveny.fluveny_backend.learning.student;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Cada regra da lista fechada da AD-9 no avaliador puro (história 3.15): só a primeira tentativa (o
 * registro) da versão publicada conta, a pulada não é Fala respondida nem Acerto, e o Estágio sem
 * Erro exige o Estágio concluído.
 */
class BadgeRuleEvaluationTest {

    private static final UnitStructure UNIT =
            new UnitStructure(
                    "unit-1",
                    "v1",
                    1,
                    ContentText.plain("Unit 1"),
                    List.of(
                            new UnitStructure.Stage(
                                    "s1", ContentText.plain("S1"), List.of("a", "b")),
                            new UnitStructure.Stage("s2", ContentText.plain("S2"), List.of("c"))));

    private final List<ActivityResult> results = new ArrayList<>();

    private static UnitStructure.Badge rule(String type, String stageKey, Integer n) {
        return new UnitStructure.Badge("k", "Name", "m", "Criteria.", type, stageKey, n);
    }

    private void add(String activityKey, String type, Outcome outcome, Integer pct, boolean help) {
        this.results.add(
                new ActivityResult(
                        "u",
                        "unit-1",
                        activityKey,
                        "s1",
                        "v1",
                        type,
                        UUID.randomUUID(),
                        outcome,
                        pct,
                        0,
                        100,
                        help,
                        Instant.EPOCH));
    }

    private boolean satisfied(UnitStructure.Badge badge, Map<String, ?> completions) {
        return BadgeRules.satisfied(badge, UNIT, this.results, completions);
    }

    @Test
    void stageCompletedNeedsThatStageCompleted() {
        UnitStructure.Badge badge = rule(UnitStructure.Badge.STAGE_COMPLETED, "s2", null);
        assertThat(satisfied(badge, Map.of("s1", true))).isFalse();
        assertThat(satisfied(badge, Map.of("s2", true))).isTrue();
        // Estágio fora da versão publicada nunca concede.
        assertThat(
                        satisfied(
                                rule(UnitStructure.Badge.STAGE_COMPLETED, "s9", null),
                                Map.of("s9", true)))
                .isFalse();
    }

    @Test
    void firstTryCorrectCountsOnlyGradedHundredsOfThePublishedVersion() {
        UnitStructure.Badge badge = rule(UnitStructure.Badge.FIRST_TRY_CORRECT_COUNT, null, 2);
        add("a", "choice", Outcome.GRADED, 100, false);
        add("b", "choice", Outcome.GRADED, 99, false);
        add("removed", "choice", Outcome.GRADED, 100, false);
        add("c", "speech", Outcome.SKIPPED, null, false);
        assertThat(satisfied(badge, Map.of())).isFalse();
        this.results.removeIf(result -> result.activityKey().equals("b"));
        add("b", "choice", Outcome.GRADED, 100, false);
        assertThat(satisfied(badge, Map.of())).isTrue();
    }

    @Test
    void speechAnsweredCountsGradedSpeechRightOrWrongButNotSkipped() {
        UnitStructure.Badge badge = rule(UnitStructure.Badge.SPEECH_ANSWERED_COUNT, null, 1);
        add("a", "speech", Outcome.SKIPPED, null, false);
        add("b", "choice", Outcome.GRADED, 100, false);
        assertThat(satisfied(badge, Map.of())).isFalse();
        add("c", "speech", Outcome.GRADED, 0, false);
        assertThat(satisfied(badge, Map.of())).isTrue();
    }

    @Test
    void extraHelpCountsTheRecordsWithExtraHelp() {
        UnitStructure.Badge badge = rule(UnitStructure.Badge.EXTRA_HELP_COUNT, null, 1);
        add("a", "free", Outcome.VIEWED, null, false);
        assertThat(satisfied(badge, Map.of())).isFalse();
        add("b", "free", Outcome.GRADED, 50, true);
        assertThat(satisfied(badge, Map.of())).isTrue();
    }

    @Test
    void aStageWithoutFirstTryErrorNeedsTheStageCompletedAllGradedRightAndNoSkip() {
        UnitStructure.Badge any =
                rule(UnitStructure.Badge.STAGE_WITHOUT_FIRST_TRY_ERROR, null, null);
        UnitStructure.Badge second =
                rule(UnitStructure.Badge.STAGE_WITHOUT_FIRST_TRY_ERROR, "s2", null);
        add("a", "choice", Outcome.GRADED, 100, false);
        add("b", "dialogue", Outcome.VIEWED, null, false);
        assertThat(satisfied(any, Map.of())).as("Estágio não concluído").isFalse();
        assertThat(satisfied(any, Map.of("s1", true))).isTrue();
        assertThat(satisfied(second, Map.of("s1", true))).as("só o s2").isFalse();

        this.results.clear();
        add("a", "choice", Outcome.GRADED, 100, false);
        add("b", "speech", Outcome.SKIPPED, null, false);
        assertThat(satisfied(any, Map.of("s1", true))).as("pulada").isFalse();

        this.results.clear();
        add("a", "dialogue", Outcome.VIEWED, null, false);
        add("b", "dialogue", Outcome.VIEWED, null, false);
        assertThat(satisfied(any, Map.of("s1", true))).as("sem Atividade corrigida").isFalse();

        this.results.clear();
        add("a", "choice", Outcome.GRADED, 100, false);
        add("b", "choice", Outcome.GRADED, 50, false);
        add("c", "choice", Outcome.GRADED, 100, false);
        assertThat(satisfied(any, Map.of("s1", true))).as("erro no s1").isFalse();
        assertThat(satisfied(any, Map.of("s1", true, "s2", true))).as("s2 sem erro").isTrue();
        assertThat(satisfied(second, Map.of("s1", true, "s2", true))).isTrue();
    }

    @Test
    void unitCompletedAndUnknownTypesAreNeverGrantedHere() {
        assertThat(satisfied(rule(UnitStructure.Badge.UNIT_COMPLETED, null, null), Map.of("s1", 1)))
                .isFalse();
        assertThat(satisfied(rule("FASTEST_LEARNER", null, 1), Map.of())).isFalse();
    }
}
