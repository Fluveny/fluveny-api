package com.fluveny.fluveny_backend.learning.grading;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.PronounVariants;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechAnswer;
import com.fluveny.fluveny_backend.content.activity.SpeechPersonalized;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Fala com escolhas anteriores (história 3.6): a matriz de I/O da spec. A frase exibida e o
 * {@code expected} dependem das Variáveis do Aluno; todas as formas listadas valem.
 */
class SpeechPersonalizedGraderTest {

    private static final String HAIR = "My hair is {avatar.hair}.";

    private static final String FALLBACK = "Nice to meet you.";

    private static SpeechActivity speech(String target, SpeechPersonalized... personalized) {
        return new SpeechActivity(
                "s2-receptionist",
                SpeechActivity.TYPE,
                ContentText.plain("It's your turn!"),
                ContentText.plain("Talk to the receptionist."),
                ContentText.plain(target),
                null,
                List.of(personalized),
                "receptionist",
                null,
                null,
                10);
    }

    private static SpeechPersonalized entry(String target) {
        return new SpeechPersonalized(ContentText.plain(target), null);
    }

    private static SpeechPersonalized entry(String whenLikes, String target) {
        return new SpeechPersonalized(ContentText.plain(target), whenLikes);
    }

    /** O pedido na cafeteria da spec. */
    private static SpeechActivity cafe() {
        return speech(
                "A coffee, please.",
                entry("tea", "Tea, please."),
                entry("coffee", "Coffee, please."));
    }

    private static StudentVars vars(Map<String, String> values) {
        return new StudentVars(values, null);
    }

    private static final StudentVars CURLY = vars(Map.of("avatar.hair", "curly"));

    private static final StudentVars COFFEE_LOVER =
            vars(Map.of("likes.tea", "dislike", "likes.coffee", "like"));

    private static GradeResult grade(SpeechActivity activity, String transcript, StudentVars vars) {
        return Grader.grade(activity, new SpeechAnswer(SpeechActivity.TYPE, transcript), vars);
    }

    private static SpeechAnswer expected(String text) {
        return new SpeechAnswer(SpeechActivity.TYPE, text);
    }

    @Test
    void theReceptionistWithTheAvatarIsRightAndExpectsThePersonalizedSentence() {
        GradeResult result = grade(speech(FALLBACK, entry(HAIR)), "my hair is curly", CURLY);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.xpAwarded()).isEqualTo(10);
        assertThat(result.items())
                .singleElement()
                .satisfies(item -> assertThat(item.itemKey()).isEqualTo("s2-receptionist"));
        assertThat(result.expected()).isEqualTo(expected(HAIR));
    }

    /** "curly" conta como palavra: 3 de 4 fica abaixo dos 80%. */
    @Test
    void theWrongAvatarIsWrong() {
        GradeResult result = grade(speech(FALLBACK, entry(HAIR)), "my hair is black", CURLY);
        assertThat(result.isCorrect()).isFalse();
        assertThat(result.expected()).isEqualTo(expected(HAIR));
    }

    @Test
    void withoutTheVariableTheExpectedIsTheTargetAndSayingItIsRight() {
        StudentVars noAvatar = vars(Map.of("likes.coffee", "like"));
        GradeResult result = grade(speech(FALLBACK, entry(HAIR)), "nice to meet you", noAvatar);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(expected(FALLBACK));
    }

    @Test
    void theCafeOrderShowsTheFirstEntryTheStudentLikes() {
        GradeResult result = grade(cafe(), "coffee please", COFFEE_LOVER);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(expected("Coffee, please."));
    }

    @Test
    void theFirstEntryThatAppliesWins() {
        StudentVars both = vars(Map.of("likes.tea", "like", "likes.coffee", "like"));
        assertThat(grade(cafe(), "x", both).expected()).isEqualTo(expected("Tea, please."));
    }

    @Test
    void anotherListedFormIsRight() {
        assertThat(grade(cafe(), "tea please", COFFEE_LOVER).isCorrect()).isTrue();
        assertThat(grade(cafe(), "a coffee please", COFFEE_LOVER).isCorrect()).isTrue();
        assertThat(grade(cafe(), "water please", COFFEE_LOVER).isCorrect()).isFalse();
    }

    @Test
    void withoutALikeTheCafeFallsBackToTheTarget() {
        StudentVars dislikesAll = vars(Map.of("likes.tea", "dislike", "likes.coffee", "dislike"));
        assertThat(grade(cafe(), "x", dislikesAll).expected())
                .isEqualTo(expected("A coffee, please."));
    }

    /** O Visitante: os placeholders saem da conferência e o expected é o target. */
    @Test
    void theVisitorGetsTheTargetAndPlaceholdersDoNotCount() {
        SpeechActivity activity = speech(FALLBACK, entry(HAIR));
        GradeResult result = grade(activity, "my hair is", StudentVars.NONE);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(expected(FALLBACK));
        assertThat(grade(activity, "nice to meet you", StudentVars.NONE).isCorrect()).isTrue();
        assertThat(grade(cafe(), "x", StudentVars.NONE).expected())
                .isEqualTo(expected("A coffee, please."));
    }

    /**
     * Uma entrada sem escolha nem whenLikes sempre se aplica, também ao Visitante. A publicação a
     * recusa ({@code PERSONALIZED_WITHOUT_CHOICE}); o corretor só não quebra com ela.
     */
    @Test
    void anEntryWithoutChoicesAlwaysApplies() {
        SpeechActivity activity = speech(FALLBACK, entry("Hello there."));
        assertThat(grade(activity, "x", StudentVars.NONE).expected())
                .isEqualTo(expected("Hello there."));
    }

    /** O whenLikes e os placeholders valem juntos: os dois precisam se cumprir. */
    @Test
    void whenLikesAndPlaceholdersMustBothHold() {
        SpeechActivity activity =
                speech(FALLBACK, entry("coffee", "I like coffee and my hair is {avatar.hair}."));
        assertThat(grade(activity, "x", COFFEE_LOVER).expected()).isEqualTo(expected(FALLBACK));
        assertThat(grade(activity, "x", CURLY).expected()).isEqualTo(expected(FALLBACK));
        StudentVars both = vars(Map.of("likes.coffee", "like", "avatar.hair", "curly"));
        assertThat(grade(activity, "x", both).expected())
                .isEqualTo(expected("I like coffee and my hair is {avatar.hair}."));
    }

    /** A aplicação olha a variante do pronome do Aluno, e o expected sai nela, cru. */
    @Test
    void theEntryIsCheckedInTheStudentPronounVariant() {
        SpeechPersonalized byPronoun =
                new SpeechPersonalized(
                        ContentText.variants(
                                new PronounVariants(
                                        "He has {avatar.eyes} eyes.",
                                        "She is my friend.",
                                        "They have {avatar.eyes} eyes.")),
                        null);
        SpeechActivity activity = speech(FALLBACK, byPronoun);
        assertThat(grade(activity, "x", new StudentVars(Map.of(), PronounSet.SHE)).expected())
                .isEqualTo(expected("She is my friend."));
        assertThat(grade(activity, "x", new StudentVars(Map.of(), PronounSet.HE)).expected())
                .isEqualTo(expected(FALLBACK));
        StudentVars blueHe = new StudentVars(Map.of("avatar.eyes", "blue"), PronounSet.HE);
        assertThat(grade(activity, "x", blueHe).expected())
                .isEqualTo(expected("He has {avatar.eyes} eyes."));
        // Todas as variantes são formas aceitas, renderizadas com as Variáveis.
        assertThat(grade(activity, "they have blue eyes", blueHe).isCorrect()).isTrue();
        assertThat(grade(activity, "they have green eyes", blueHe).isCorrect()).isFalse();
    }

    /** O nome segue de fora: o App o troca pelo token, e o placeholder não conta. */
    @Test
    void theNameStaysATokenNextToTheChoices() {
        SpeechActivity activity =
                speech(FALLBACK, entry("I'm {name} and my hair is {avatar.hair}."));
        GradeResult result = grade(activity, "i'm {name} and my hair is curly", CURLY);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected())
                .isEqualTo(expected("I'm {name} and my hair is {avatar.hair}."));
    }

    @Test
    void theFixtureIsGradedWithTheStudentChoices() throws Exception {
        Activity activity;
        try (InputStream in =
                SpeechPersonalizedGraderTest.class.getResourceAsStream(
                        "/content-fixtures/activities/speech-activity-full.json")) {
            activity = JsonMapper.builder().build().readValue(in, Activity.class);
        }
        StudentVars student = new StudentVars(Map.of("avatar.hair", "curly"), PronounSet.SHE);
        GradeResult result =
                Grader.grade(
                        activity,
                        new SpeechAnswer(
                                SpeechActivity.TYPE,
                                "hi alex i'm {name} my hair is curly she is my friend"),
                        student);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected())
                .isEqualTo(
                        expected(
                                "Hi Alex, I'm {name}. My hair is {avatar.hair}. She is my friend."));
    }
}
