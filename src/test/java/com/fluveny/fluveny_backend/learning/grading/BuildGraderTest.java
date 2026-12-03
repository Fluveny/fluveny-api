package com.fluveny.fluveny_backend.learning.grading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.BuildAnswer;
import com.fluveny.fluveny_backend.content.activity.BuildBlock;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.PronounVariants;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * O corretor do Build a Sentence (história 3.5, FR-20) contra a fixture cheia: blocos {@code I},
 * {@code don't}, {@code like}, {@code cake}, {@code likes} e {@code cookies}, forma aceita "I don't
 * like cake.", {@code xp} 10. A matriz de I/O da spec.
 */
class BuildGraderTest {

    private static BuildActivity activity;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in =
                BuildGraderTest.class.getResourceAsStream(
                        "/content-fixtures/activities/build-activity-full.json")) {
            activity = (BuildActivity) JsonMapper.builder().build().readValue(in, Activity.class);
        }
        assertThat(activity.blocks()).hasSize(6);
        assertThat(activity.xp()).isEqualTo(10);
    }

    private static BuildAnswer answer(String... blockKeys) {
        return new BuildAnswer(BuildActivity.TYPE, Arrays.asList(blockKeys));
    }

    private static GradeResult grade(BuildActivity build, BuildAnswer answer) {
        return Grader.grade(build, answer, StudentVars.NONE);
    }

    private static BuildActivity build(List<String> accepted, String... blocks) {
        List<BuildBlock> list = new ArrayList<>();
        for (int i = 0; i < blocks.length; i += 2) {
            list.add(new BuildBlock(blocks[i], ContentText.plain(blocks[i + 1])));
        }
        return new BuildActivity(
                "s3-build",
                BuildActivity.TYPE,
                ContentText.plain("Build"),
                null,
                list,
                0,
                accepted.stream().map(ContentText::plain).toList(),
                null,
                8);
    }

    @Test
    void theRightSentenceIsOneRightItemWith100AndTheFullXp() {
        GradeResult result = grade(activity, answer("i", "dont", "like", "cake"));

        assertThat(result.outcome()).isEqualTo(Outcome.GRADED);
        assertThat(result.resultPct()).isEqualTo(100);
        assertThat(result.xpAwarded()).isEqualTo(10);
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.items())
                .extracting(GradeResult.Item::itemKey, GradeResult.Item::correct)
                .containsExactly(tuple("s3-build-cake", true));
        assertThat(result.items().get(0).justification())
                .isEqualTo(ContentText.plain("We use **don't** before the verb."));
        assertThat(result.expected()).isEqualTo(answer("i", "dont", "like", "cake"));
    }

    @Test
    void theWrongOrderIsOneWrongItemWithZero() {
        GradeResult result = grade(activity, answer("like", "i", "dont", "cake"));

        assertThat(result.resultPct()).isZero();
        assertThat(result.xpAwarded()).isZero();
        assertThat(result.isCorrect()).isFalse();
        assertThat(result.items())
                .extracting(GradeResult.Item::itemKey, GradeResult.Item::correct)
                .containsExactly(tuple("s3-build-cake", false));
        // O expected sai sempre; quem devolve ao cliente decide quando mostrar.
        assertThat(result.expected()).isEqualTo(answer("i", "dont", "like", "cake"));
    }

    @Test
    void anIncompleteOrLongerSentenceIsWrong() {
        assertThat(grade(activity, answer("i", "dont", "like")).isCorrect()).isFalse();
        assertThat(grade(activity, answer("i", "dont", "like", "cake", "cookies")).isCorrect())
                .isFalse();
    }

    /** Matriz: a forma aceita "I do not like cake." e o bloco "don't": a contração expande. */
    @Test
    void aContractionMatchesTheExpandedForm() {
        BuildActivity build =
                build(
                        List.of("I do not like cake."),
                        "i",
                        "I",
                        "dont",
                        "don't",
                        "like",
                        "like",
                        "cake",
                        "cake");
        assertThat(grade(build, answer("i", "dont", "like", "cake")).isCorrect()).isTrue();
    }

    @Test
    void blocksWithTheSameTextAreInterchangeable() {
        BuildActivity build =
                build(
                        List.of("The cat and the dog."),
                        "the-1",
                        "the",
                        "cat",
                        "cat",
                        "and",
                        "and",
                        "the-2",
                        "The",
                        "dog",
                        "dog");
        assertThat(grade(build, answer("the-2", "cat", "and", "the-1", "dog")).isCorrect())
                .isTrue();
        assertThat(grade(build, answer("the-1", "cat", "and", "the-2", "dog")).isCorrect())
                .isTrue();
    }

    @Test
    void anyAcceptedFormCountsAndTheFirstIsTheExpected() {
        BuildActivity build =
                build(
                        List.of("Nice to meet you.", "You meet nice to."),
                        "nice",
                        "Nice",
                        "to",
                        "to",
                        "meet",
                        "meet",
                        "you",
                        "you");
        GradeResult result = grade(build, answer("you", "meet", "nice", "to"));
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(answer("nice", "to", "meet", "you"));
    }

    @Test
    void placeholdersCountAsWords() {
        BuildActivity build =
                build(List.of("I'm {name}."), "im", "I'm", "name", "{name}", "alex", "Alex");
        assertThat(grade(build, answer("im", "name")).isCorrect()).isTrue();
        assertThat(grade(build, answer("im", "alex")).isCorrect()).isFalse();
    }

    /**
     * Texto com variantes de pronome: vale a frase em qualquer variante (o Visitante não manda
     * pronome), e o {@code expected} é a montagem na variante do aluno.
     */
    @Test
    void pronounVariantsAreAcceptedAndTheExpectedFollowsThePronoun() {
        ContentText subject = ContentText.variants(new PronounVariants("He", "She", "They"));
        ContentText verb = ContentText.variants(new PronounVariants("is", "is", "are"));
        BuildActivity build =
                new BuildActivity(
                        "s3-build-happy",
                        BuildActivity.TYPE,
                        ContentText.plain("Build"),
                        null,
                        List.of(
                                new BuildBlock("subject", subject),
                                new BuildBlock("verb", verb),
                                new BuildBlock("happy", ContentText.plain("happy")),
                                new BuildBlock("not", ContentText.plain("not"))),
                        1,
                        List.of(
                                ContentText.variants(
                                        new PronounVariants(
                                                "He is happy.",
                                                "She is happy.",
                                                "They are happy."))),
                        null,
                        6);
        GradeResult result =
                Grader.grade(
                        build,
                        answer("subject", "verb", "happy"),
                        new StudentVars(Map.of(), PronounSet.SHE));
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.xpAwarded()).isEqualTo(6);
        assertThat(result.expected()).isEqualTo(answer("subject", "verb", "happy"));
        assertThat(grade(build, answer("verb", "subject", "happy")).isCorrect()).isFalse();
    }

    /**
     * A frase numa variante vale só contra as formas na mesma variante: com o pronome do Aluno
     * ({@code he}), "He are happy" está errada, mesmo batendo com "They are happy". O Visitante,
     * sem pronome, vale em qualquer uma das três.
     */
    @Test
    void theSentenceIsComparedOnlyWithTheFormsOfTheSamePronoun() {
        BuildActivity build =
                new BuildActivity(
                        "s3-build-happy",
                        BuildActivity.TYPE,
                        ContentText.plain("Build"),
                        null,
                        List.of(
                                new BuildBlock(
                                        "subject",
                                        ContentText.variants(
                                                new PronounVariants("He", "She", "They"))),
                                new BuildBlock("is", ContentText.plain("is")),
                                new BuildBlock("are", ContentText.plain("are")),
                                new BuildBlock("happy", ContentText.plain("happy"))),
                        1,
                        List.of(
                                ContentText.variants(
                                        new PronounVariants(
                                                "He is happy.",
                                                "She is happy.",
                                                "They are happy."))),
                        null,
                        6);
        StudentVars he = new StudentVars(Map.of(), PronounSet.HE);
        assertThat(Grader.grade(build, answer("subject", "are", "happy"), he).isCorrect())
                .isFalse();
        assertThat(Grader.grade(build, answer("subject", "is", "happy"), he).isCorrect()).isTrue();
        assertThat(grade(build, answer("subject", "are", "happy")).isCorrect()).isTrue();
    }

    /**
     * Com um bloco de duas palavras, o {@code expected} usa exatamente {@code blocks − leftOver}
     * blocos, o número que o aviso do App promete, mesmo havendo montagem com outro número.
     */
    @Test
    void theExpectedUsesTheNumberOfBlocksTheLeftOverPromises() {
        BuildActivity build =
                new BuildActivity(
                        "s3-build",
                        BuildActivity.TYPE,
                        ContentText.plain("Build"),
                        null,
                        List.of(
                                new BuildBlock("i", ContentText.plain("I")),
                                new BuildBlock("dont", ContentText.plain("don't")),
                                new BuildBlock("like", ContentText.plain("like")),
                                new BuildBlock("cake", ContentText.plain("cake")),
                                new BuildBlock("likecake", ContentText.plain("like cake")),
                                new BuildBlock("tea", ContentText.plain("tea"))),
                        3,
                        List.of(ContentText.plain("I don't like cake.")),
                        null,
                        8);
        GradeResult result = grade(build, answer("i", "dont", "likecake"));
        assertThat(result.isCorrect()).isTrue();
        assertThat(result.expected()).isEqualTo(answer("i", "dont", "likecake"));
    }

    @Test
    void theSameAnswerAlwaysGivesTheSameResult() {
        BuildAnswer answer = answer("i", "dont", "like", "cake");
        assertThat(grade(activity, answer)).isEqualTo(grade(activity, answer));
    }

    @Test
    void aRepeatedBlockIsInvalid() {
        expectInvalid(answer("i", "dont", "like", "like", "cake"));
    }

    @Test
    void anUnknownBlockIsInvalid() {
        expectInvalid(answer("i", "dont", "love", "cake"));
    }

    @Test
    void anEmptyListIsInvalid() {
        expectInvalid(answer());
    }

    @Test
    void aNullBlockIsInvalid() {
        expectInvalid(answer("i", null, "like", "cake"));
    }

    @Test
    void anAnswerOfAnotherTypeIsInvalid() {
        expectInvalid(new BuildAnswer(GapsActivity.TYPE, List.of("i", "dont", "like", "cake")));
    }

    private static void expectInvalid(BuildAnswer answer) {
        assertThatThrownBy(() -> grade(activity, answer))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus().value()).isEqualTo(400);
                            assertThat(ex.getCode()).isEqualTo("INVALID_ANSWER");
                        });
    }
}
