package com.fluveny.fluveny_backend.learning.grading;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.FreeActivity;
import com.fluveny.fluveny_backend.content.activity.FreeAnswer;
import com.fluveny.fluveny_backend.content.activity.FreeExtraHelp;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.GapsAnswer;
import com.fluveny.fluveny_backend.content.activity.GapsAnswerItem;
import com.fluveny.fluveny_backend.content.activity.GapsItem;
import com.fluveny.fluveny_backend.content.activity.GapsPersonalized;
import com.fluveny.fluveny_backend.content.activity.GapsWord;
import com.fluveny.fluveny_backend.content.activity.PronounVariants;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * As lacunas com as escolhas do Aluno (história 3.7): a matriz de I/O da spec sobre a ficha do
 * perfil acadêmico final (nome, cabelo, olhos, "I like"). Com alguma entrada de {@code
 * personalized} aplicável, valem só elas; sem nenhuma, vale o {@code accepted} (a reserva).
 */
class GapsPersonalizedGraderTest {

    private static final String NAME = "name";

    private static final String HAIR = "hair";

    private static final String EYES = "eyes";

    private static final String LIKE = "like";

    private static ContentText text(String value) {
        return ContentText.plain(value);
    }

    private static List<ContentText> texts(String... values) {
        return Arrays.stream(values).map(ContentText::plain).toList();
    }

    private static GapsPersonalized entry(String accepted) {
        return new GapsPersonalized(text(accepted), null);
    }

    private static GapsPersonalized likes(String itemKey) {
        return new GapsPersonalized(text(itemKey), itemKey);
    }

    private static final List<GapsItem> ITEMS =
            List.of(
                    new GapsItem(NAME, texts("{name}"), null, null),
                    new GapsItem(
                            HAIR,
                            texts("curly", "straight", "wavy"),
                            List.of(entry("{avatar.hair}")),
                            text("Use the hair you chose.")),
                    new GapsItem(
                            EYES, texts("brown", "blue"), List.of(entry("{avatar.eyes}")), null),
                    new GapsItem(
                            LIKE,
                            texts("coffee", "tea", "cake"),
                            List.of(likes("coffee"), likes("tea"), likes("cake")),
                            null));

    /** A ficha do exemplo da spec. */
    private static final GapsActivity PROFILE =
            new GapsActivity(
                    "s4-profile",
                    GapsActivity.TYPE,
                    text("Student profile"),
                    null,
                    true,
                    GapsActivity.MODE_BANK,
                    texts("My name is ___.", "My hair is ___.", "My eyes are ___.", "I like ___."),
                    ITEMS,
                    List.of(
                            new GapsWord("me", text("{name}")),
                            new GapsWord("alex", text("Alex")),
                            new GapsWord("curly", text("curly")),
                            new GapsWord("straight", text("straight")),
                            new GapsWord("brown", text("brown")),
                            new GapsWord("coffee", text("coffee")),
                            new GapsWord("tea", text("tea")),
                            new GapsWord("cake", text("cake"))),
                    20);

    /** Cabelo {@code curly}, olhos {@code brown}, gosta de café e bolo, não gosta de chá. */
    private static final StudentVars STUDENT =
            new StudentVars(
                    Map.of(
                            "avatar.hair", "curly",
                            "avatar.eyes", "brown",
                            "likes.coffee", "like",
                            "likes.tea", "dislike",
                            "likes.cake", "like"),
                    PronounSet.SHE);

    private static GapsAnswer answer(String name, String hair, String eyes, String like) {
        return new GapsAnswer(
                GapsActivity.TYPE,
                List.of(
                        new GapsAnswerItem(NAME, name),
                        new GapsAnswerItem(HAIR, hair),
                        new GapsAnswerItem(EYES, eyes),
                        new GapsAnswerItem(LIKE, like)));
    }

    private static GradeResult grade(GapsAnswer answer, StudentVars vars) {
        return Grader.grade(PROFILE, answer, vars);
    }

    private static boolean right(GradeResult result, String itemKey) {
        return result.items().stream()
                .filter(item -> item.itemKey().equals(itemKey))
                .findFirst()
                .orElseThrow()
                .correct();
    }

    private static List<String> expected(GradeResult result) {
        List<String> values = new ArrayList<>();
        ((GapsAnswer) result.expected()).items().forEach(item -> values.add(item.value()));
        return values;
    }

    @Test
    void theWholeProfileRightIs100PercentWithTheFullXp() {
        GradeResult result = grade(answer("{name}", "curly", "brown", "cake"), STUDENT);
        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(result.xpAwarded()).isEqualTo(20);
        assertThat(result.items()).allMatch(GradeResult.Item::correct);
    }

    @Test
    void theExpectedIsTheFirstApplicableEntryRaw() {
        GradeResult result = grade(answer("{name}", "curly", "brown", "cake"), STUDENT);
        assertThat(expected(result))
                .containsExactly("{name}", "{avatar.hair}", "{avatar.eyes}", "coffee");
    }

    @Test
    void theFallbackDoesNotCountWhenAnEntryApplies() {
        GradeResult result = grade(answer("{name}", "straight", "brown", "cake"), STUDENT);
        assertThat(right(result, HAIR)).isFalse();
        assertThat(result.resultPct()).isEqualTo(75);
        assertThat(result.xpAwarded()).isEqualTo(15);
        // A justificativa do item errado segue a 1.17.
        assertThat(result.items().get(1).justification())
                .isEqualTo(text("Use the hair you chose."));
    }

    @Test
    void anyLikedItemIsRightAndADislikedOneIsWrong() {
        assertThat(right(grade(answer("{name}", "curly", "brown", "coffee"), STUDENT), LIKE))
                .isTrue();
        assertThat(right(grade(answer("{name}", "curly", "brown", "cake"), STUDENT), LIKE))
                .isTrue();
        assertThat(right(grade(answer("{name}", "curly", "brown", "tea"), STUDENT), LIKE))
                .isFalse();
    }

    @Test
    void withNoLikedItemTheFallbackCounts() {
        StudentVars teaHater = new StudentVars(Map.of("likes.tea", "dislike"), null);
        GradeResult result = grade(answer("{name}", "wavy", "blue", "tea"), teaHater);
        assertThat(right(result, LIKE)).isTrue();
        assertThat(expected(result).get(3)).isEqualTo("coffee");
    }

    @Test
    void withoutTheAvatarTheFallbackCountsAndTheExpectedIsTheFirstAccepted() {
        StudentVars noAvatar = new StudentVars(Map.of("likes.coffee", "like"), PronounSet.HE);
        GradeResult result = grade(answer("{name}", "straight", "blue", "coffee"), noAvatar);
        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(expected(result)).containsExactly("{name}", "curly", "brown", "coffee");
    }

    @Test
    void theVisitorGradesByTheFallback() {
        GradeResult result = grade(answer("{name}", "straight", "blue", "tea"), StudentVars.NONE);
        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(expected(result)).containsExactly("{name}", "curly", "brown", "coffee");
        assertThat(grade(answer("{name}", "red", "blue", "juice"), StudentVars.NONE).resultPct())
                .isEqualTo(50);
    }

    @Test
    void theNameIsTheTokenAndAnotherNameIsWrong() {
        assertThat(right(grade(answer("{name}", "curly", "brown", "cake"), STUDENT), NAME))
                .isTrue();
        assertThat(right(grade(answer("Alex", "curly", "brown", "cake"), STUDENT), NAME)).isFalse();
    }

    @Test
    void theAvatarValueIsNotTheToken() {
        // O App manda a palavra do chip, não o placeholder.
        assertThat(right(grade(answer("{name}", "{avatar.hair}", "brown", "cake"), STUDENT), HAIR))
                .isFalse();
    }

    @Test
    void anEntryAppliesInThePronounVariantOfTheStudent() {
        GapsItem item =
                new GapsItem(
                        "she",
                        texts("he"),
                        List.of(
                                new GapsPersonalized(
                                        ContentText.variants(
                                                new PronounVariants("he", "{avatar.hair}", "they")),
                                        null)),
                        null);
        GapsActivity one =
                new GapsActivity(
                        "s4-one",
                        GapsActivity.TYPE,
                        text("One"),
                        null,
                        null,
                        GapsActivity.MODE_TYPED,
                        texts("___"),
                        List.of(item),
                        null,
                        4);
        GapsAnswer curly =
                new GapsAnswer(GapsActivity.TYPE, List.of(new GapsAnswerItem("she", "curly")));
        StudentVars she = new StudentVars(Map.of("avatar.hair", "curly"), PronounSet.SHE);
        assertThat(Grader.grade(one, curly, she).resultPct()).isEqualTo(100);
        // Na variante he a entrada não tem escolha e se aplica: "he" vale, a reserva não.
        StudentVars he = new StudentVars(Map.of(), PronounSet.HE);
        assertThat(Grader.grade(one, curly, he).resultPct()).isZero();
    }

    @Test
    void theExtraHelpOfTheFreeAnswerFollowsTheSameRule() {
        FreeActivity free =
                new FreeActivity(
                        "s4-about-you",
                        FreeActivity.TYPE,
                        text("Your Answer"),
                        text("Tell me about you!"),
                        text("My hair is {avatar.hair}."),
                        new FreeExtraHelp(
                                null,
                                texts("My hair is ___."),
                                List.of(ITEMS.get(1)),
                                List.of(
                                        new GapsWord("curly", text("curly")),
                                        new GapsWord("straight", text("straight")))),
                        8);
        FreeAnswer straight =
                new FreeAnswer(FreeActivity.TYPE, List.of(new GapsAnswerItem(HAIR, "straight")));
        GradeResult withAvatar = Grader.grade(free, straight, STUDENT);
        assertThat(withAvatar.resultPct()).isZero();
        assertThat(((FreeAnswer) withAvatar.expected()).items().getFirst().value())
                .isEqualTo("{avatar.hair}");
        GradeResult visitor = Grader.grade(free, straight, StudentVars.NONE);
        assertThat(visitor.resultPct()).isEqualTo(100);
        assertThat(visitor.xpAwarded()).isEqualTo(8);
    }
}
