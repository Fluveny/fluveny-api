package com.fluveny.fluveny_backend.learning.grading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.VennActivity;
import com.fluveny.fluveny_backend.content.activity.VennAnswer;
import com.fluveny.fluveny_backend.content.activity.VennPlacement;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * O corretor do Diagrama de Venn (história 3.11, FR-20) contra a fixture cheia: coffee e cake (Alex
 * gosta), tea e sandwich (Alex não gosta), {@code xp} 20. O Aluno da matriz gosta de coffee e tea,
 * não gosta de cake e sandwich. A matriz de I/O da spec.
 */
class VennGraderTest {

    private static final String COFFEE = "s3-venn-diagram-coffee";

    private static final String TEA = "s3-venn-diagram-tea";

    private static final String CAKE = "s3-venn-diagram-cake";

    private static final String SANDWICH = "s3-venn-diagram-sandwich";

    /** O Aluno da matriz: gosta de coffee e tea, não gosta de cake e sandwich. */
    private static final StudentVars STUDENT =
            vars("coffee", "like", "tea", "like", "cake", "dislike", "sandwich", "dislike");

    private static VennActivity activity;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in =
                VennGraderTest.class.getResourceAsStream(
                        "/content-fixtures/activities/venn-activity-full.json")) {
            activity = (VennActivity) JsonMapper.builder().build().readValue(in, Activity.class);
        }
        assertThat(activity.items()).hasSize(4);
        assertThat(activity.xp()).isEqualTo(20);
    }

    private static StudentVars vars(String... likes) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < likes.length; i += 2) {
            values.put("likes." + likes[i], likes[i + 1]);
        }
        return new StudentVars(values, null);
    }

    /** Pares itemKey, área. */
    private static VennAnswer answer(String... placements) {
        List<VennPlacement> list = new ArrayList<>();
        for (int i = 0; i < placements.length; i += 2) {
            list.add(new VennPlacement(placements[i], placements[i + 1]));
        }
        return new VennAnswer(VennActivity.TYPE, list);
    }

    private static GradeResult grade(VennAnswer answer, StudentVars vars) {
        return Grader.grade(activity, answer, vars);
    }

    /** Matriz "Acerto": coffee em both, tea em student, cake em alex, sandwich fora. */
    @Test
    void theRightAreasAreFourRightItemsWith100AndTheFullXp() {
        VennAnswer right = answer(COFFEE, "both", TEA, "student", CAKE, "alex");
        GradeResult result = grade(right, STUDENT);

        assertThat(result.outcome()).isEqualTo(Outcome.GRADED);
        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(result.xpAwarded()).isEqualTo(20);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.items())
                .extracting(GradeResult.Item::itemKey, GradeResult.Item::correct)
                .containsExactly(
                        tuple(COFFEE, true),
                        tuple(TEA, true),
                        tuple(CAKE, true),
                        tuple(SANDWICH, true));
        assertThat(result.items().getFirst().justification())
                .isEqualTo(activity.items().getFirst().justification());
        assertThat(result.expected()).isEqualTo(right);
    }

    /** Matriz "Erro parcial": coffee em student com Alex gostando. */
    @Test
    void coffeeInStudentIsWrongAndTheExpectedHasItInBoth() {
        GradeResult result =
                grade(answer(COFFEE, "student", TEA, "student", CAKE, "alex"), STUDENT);

        assertThat(result.items())
                .extracting(GradeResult.Item::itemKey, GradeResult.Item::correct)
                .containsExactly(
                        tuple(COFFEE, false),
                        tuple(TEA, true),
                        tuple(CAKE, true),
                        tuple(SANDWICH, true));
        assertThat(result.resultPct()).isEqualTo(75);
        assertThat(result.xpAwarded()).isEqualTo(15);
        assertThat(((VennAnswer) result.expected()).placements())
                .extracting(VennPlacement::itemKey, VennPlacement::area)
                .containsExactly(tuple(COFFEE, "both"), tuple(TEA, "student"), tuple(CAKE, "alex"));
    }

    /** Matriz "Sem gosto gravado": sem likes.tea, tea conta como não gosta e o certo é fora. */
    @Test
    void withoutTheLikeSavedTheItemCountsAsNotLiked() {
        StudentVars noTea = vars("coffee", "like", "cake", "dislike", "sandwich", "dislike");
        GradeResult result = grade(answer(COFFEE, "both", TEA, "student", CAKE, "alex"), noTea);

        assertThat(result.items())
                .extracting(GradeResult.Item::itemKey, GradeResult.Item::correct)
                .containsExactly(
                        tuple(COFFEE, true),
                        tuple(TEA, false),
                        tuple(CAKE, true),
                        tuple(SANDWICH, true));
        assertThat(((VennAnswer) result.expected()).placements())
                .extracting(VennPlacement::itemKey)
                .containsExactly(COFFEE, CAKE);
    }

    /** O Visitante não tem gostos no servidor: só os de Alex contam, e tudo o mais fica fora. */
    @Test
    void theVisitorLikesNothing() {
        GradeResult result = grade(answer(COFFEE, "alex", CAKE, "alex"), StudentVars.NONE);

        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(((VennAnswer) result.expected()).placements())
                .extracting(VennPlacement::itemKey, VennPlacement::area)
                .containsExactly(tuple(COFFEE, "alex"), tuple(CAKE, "alex"));
    }

    /** Lista vazia vale: todos fora. Certo só onde nenhum dos dois gosta. */
    @Test
    void anEmptyAnswerLeavesEveryItemOut() {
        GradeResult result = grade(answer(), STUDENT);

        assertThat(result.items())
                .extracting(GradeResult.Item::correct)
                .containsExactly(false, false, false, true);
        assertThat(result.resultPct()).isEqualTo(25);
        assertThat(result.xpAwarded()).isEqualTo(5);
    }

    /** Item posto numa área quando o certo é fora está errado. */
    @Test
    void anItemNobodyLikesPlacedInAnAreaIsWrong() {
        GradeResult result =
                grade(
                        answer(COFFEE, "both", TEA, "student", CAKE, "alex", SANDWICH, "both"),
                        STUDENT);
        assertThat(result.items().getLast().correct()).isFalse();
    }

    @Test
    void anUnknownItemIsInvalid() {
        expectInvalid(answer("s3-venn-diagram-pizza", "both"));
    }

    @Test
    void aRepeatedItemIsInvalid() {
        expectInvalid(answer(COFFEE, "both", COFFEE, "alex"));
    }

    /** Matriz "Resposta inválida": a área neither não existe (fora é ficar no banco). */
    @Test
    void anAreaOutsideTheEnumIsInvalid() {
        expectInvalid(answer(COFFEE, "neither"));
    }

    @Test
    void aNullPlacementIsInvalid() {
        List<VennPlacement> placements = new ArrayList<>();
        placements.add(null);
        expectInvalid(new VennAnswer(VennActivity.TYPE, placements));
    }

    @Test
    void anAnswerOfAnotherTypeIsInvalid() {
        expectInvalid(new VennAnswer(BuildActivity.TYPE, List.of()));
    }

    private static void expectInvalid(VennAnswer answer) {
        assertThatThrownBy(() -> grade(answer, STUDENT))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus().value()).isEqualTo(400);
                            assertThat(ex.getCode()).isEqualTo("INVALID_ANSWER");
                        });
    }
}
