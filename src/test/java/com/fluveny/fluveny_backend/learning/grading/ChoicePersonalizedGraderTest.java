package com.fluveny.fluveny_backend.learning.grading;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceAnswer;
import com.fluveny.fluveny_backend.content.activity.ChoiceAnswerItem;
import com.fluveny.fluveny_backend.content.activity.ChoiceItem;
import com.fluveny.fluveny_backend.content.activity.ChoiceOption;
import com.fluveny.fluveny_backend.content.activity.ChoicePersonalized;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A Escolha corrigida pelo gosto do Aluno (história 3.8): o Venn simplificado do Estágio 3, um item
 * por gosto do Swipe. A matriz de I/O da spec: com {@code likes.coffee = like}, "both" é Acerto e
 * "Alex likes" é Erro; com {@code dislike}, sem valor ou Visitante, vale a reserva.
 */
class ChoicePersonalizedGraderTest {

    private static final String ALEX = "alex-likes";

    private static final String ME = "i-like";

    private static final String BOTH = "both";

    private static final String NEITHER = "neither";

    private static ChoiceItem item(String itemKey, String fallback, ChoicePersonalized... entries) {
        return new ChoiceItem(
                itemKey,
                ContentText.plain(itemKey),
                List.of(
                        new ChoiceOption(ALEX, ContentText.plain("Alex likes"), null, null),
                        new ChoiceOption(ME, ContentText.plain("I like"), null, null),
                        new ChoiceOption(BOTH, ContentText.plain("both"), null, null),
                        new ChoiceOption(NEITHER, ContentText.plain("neither of us"), null, null)),
                fallback,
                ContentText.plain("J"),
                (entries.length == 0) ? null : List.of(entries));
    }

    /** Alex gosta de coffee e não de tea; o item sem personalized fica como sempre. */
    private static final ChoiceActivity VENN =
            new ChoiceActivity(
                    "s3-venn",
                    ChoiceActivity.TYPE,
                    ChoiceActivity.VARIANT_QA,
                    ContentText.plain("Venn"),
                    null,
                    List.of(
                            item("coffee", ALEX, new ChoicePersonalized("coffee", BOTH)),
                            item("tea", NEITHER, new ChoicePersonalized("tea", ME)),
                            item("plain", ALEX)),
                    10);

    private static ChoiceAnswer answer(String coffee, String tea) {
        return new ChoiceAnswer(
                ChoiceActivity.TYPE,
                List.of(
                        new ChoiceAnswerItem("coffee", coffee),
                        new ChoiceAnswerItem("tea", tea),
                        new ChoiceAnswerItem("plain", ALEX)));
    }

    private static StudentVars likes(String coffee, String tea) {
        Map<String, String> values = new java.util.HashMap<>();
        if (coffee != null) {
            values.put("likes.coffee", coffee);
        }
        if (tea != null) {
            values.put("likes.tea", tea);
        }
        return new StudentVars(values, null);
    }

    private static List<Boolean> correct(GradeResult result) {
        return result.items().stream().map(GradeResult.Item::correct).toList();
    }

    @Test
    void aLikedItemMakesBothRightAndTheFallbackWrong() {
        StudentVars vars = likes("like", "like");

        GradeResult both = Grader.grade(VENN, answer(BOTH, ME), vars);
        assertThat(correct(both)).containsExactly(true, true, true);
        assertThat(both.resultPct()).isEqualTo(100);
        assertThat(both.xpAwarded()).isEqualTo(10);
        // O expected traz a opção certa para este Aluno.
        assertThat(both.expected()).isEqualTo(answer(BOTH, ME));

        GradeResult alex = Grader.grade(VENN, answer(ALEX, NEITHER), vars);
        assertThat(correct(alex)).containsExactly(false, false, true);
        assertThat(alex.expected()).isEqualTo(answer(BOTH, ME));
    }

    @Test
    void dislikeOrNoValueFallsBackToTheCorrectOptionKey() {
        for (StudentVars vars :
                List.of(likes("dislike", "dislike"), likes(null, null), StudentVars.NONE)) {
            GradeResult result = Grader.grade(VENN, answer(ALEX, NEITHER), vars);
            assertThat(correct(result)).as(vars.toString()).containsExactly(true, true, true);
            assertThat(result.expected()).isEqualTo(answer(ALEX, NEITHER));

            GradeResult both = Grader.grade(VENN, answer(BOTH, ME), vars);
            assertThat(correct(both)).containsExactly(false, false, true);
        }
    }

    @Test
    void eachItemFollowsItsOwnLike() {
        GradeResult result = Grader.grade(VENN, answer(BOTH, NEITHER), likes("like", "dislike"));

        assertThat(correct(result)).containsExactly(true, true, true);
        assertThat(result.expected()).isEqualTo(answer(BOTH, NEITHER));
    }

    @Test
    void theFirstApplicableEntryWins() {
        ChoiceActivity activity =
                new ChoiceActivity(
                        "s3-venn",
                        ChoiceActivity.TYPE,
                        null,
                        ContentText.plain("Venn"),
                        null,
                        List.of(
                                item(
                                        "coffee",
                                        ALEX,
                                        new ChoicePersonalized("tea", NEITHER),
                                        new ChoicePersonalized("coffee", BOTH),
                                        new ChoicePersonalized("coffee", ME))),
                        10);
        ChoiceAnswer both =
                new ChoiceAnswer(
                        ChoiceActivity.TYPE, List.of(new ChoiceAnswerItem("coffee", BOTH)));

        GradeResult result = Grader.grade(activity, both, likes("like", "dislike"));

        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(both);
    }
}
