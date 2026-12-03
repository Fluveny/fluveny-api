package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * As regras do Build a Sentence (história 3.5): toda forma aceita, em cada variante de pronome, se
 * monta com blocos distintos usando exatamente {@code blocks − leftOver} blocos ({@code
 * SENTENCE_NOT_ASSEMBLABLE}), {@code leftOver} menor que o número de blocos e {@code blockKey}
 * único na Atividade ({@code DUPLICATE_KEY}). O Build a Sentence da fixture de fidelidade (blocos
 * {@code I}, {@code don't}, {@code like}, {@code cake}, {@code likes}, {@code cookies}; {@code
 * leftOver} 2; "I don't like cake.") entra no fim do Estágio {@code s2-where-from} da fixture
 * {@code valid}.
 */
class BuildRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private static final String KEY = "s3-build-cake";

    private ObjectNode bundle;

    private ArrayNode activities;

    private ObjectNode build;

    private String at;

    @BeforeEach
    void addTheBuild() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        this.activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        this.build = fixture("build-activity-full.json");
        this.activities.add(this.build);
        this.at = "/activities/" + (this.activities.size() - 1);
    }

    private static ObjectNode fixture(String name) throws Exception {
        try (InputStream in =
                BuildRulesTest.class.getResourceAsStream("/content-fixtures/activities/" + name)) {
            return (ObjectNode) MAPPER.readTree(in);
        }
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ArrayNode accepted() {
        return (ArrayNode) this.build.get("accepted");
    }

    private ObjectNode block(int index) {
        return (ObjectNode) this.build.get("blocks").get(index);
    }

    @Test
    void theFullBuildIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void theMinimalBuildIsValid() throws Exception {
        this.activities.set(this.activities.size() - 1, fixture("build-activity-minimal.json"));
        assertThat(errors()).isEmpty();
    }

    /** Matriz: "I hate cake" sem o bloco "hate". */
    @Test
    void aFormWithoutItsWordsIsNotAssemblable() {
        accepted().set(0, "I hate cake.");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/accepted/0",
                                KEY,
                                ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    /** Cada bloco entra uma vez: "cake" duas vezes não se monta com um bloco "cake". */
    @Test
    void aBlockIsUsedOnlyOnce() {
        accepted().set(0, "I don't like cake cake.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/accepted/0", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    /** Matriz: monta com 4 de 6 blocos, e o leftOver 1 diria 5. */
    @Test
    void aWrongLeftOverIsReportedAtLeftOver() {
        this.build.put("leftOver", 1);
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/leftOver",
                                KEY,
                                ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    /** Todas as formas usam o mesmo número de blocos. */
    @Test
    void aFormWithAnotherNumberOfBlocksIsReportedAtLeftOver() {
        accepted().add("I don't like cake cookies.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/leftOver", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    @Test
    void aLeftOverEqualToTheBlocksIsReportedOnce() {
        this.build.put("leftOver", 6);
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/leftOver", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    @Test
    void aNegativeLeftOverIsASchemaViolation() {
        this.build.put("leftOver", -1);
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void caseAndPunctuationDoNotMatter() {
        accepted().add("i DON’T like cake!");
        assertThat(errors()).isEmpty();
    }

    /**
     * O validador não expande contrações: é mais estrito que o corretor. "I do not like cake." não
     * se monta com o bloco "don't".
     */
    @Test
    void contractionsAreNotExpandedByTheValidator() {
        accepted().add("I do not like cake.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/accepted/1", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    /** Um bloco pode ter mais de uma palavra, e a frase se monta pelas palavras. */
    @Test
    void aBlockWithManyWordsCountsAsOne() {
        block(4).put("text", "like cake");
        this.build.put("leftOver", 1);
        accepted().set(0, "I don't like cake.");
        // Monta com 4 (I·don't·like·cake) ou 3 (I·don't·"like cake"); 6 − 1 = 5 não bate.
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/leftOver", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
        this.build.put("leftOver", 3);
        assertThat(errors()).isEmpty();
    }

    @Test
    void placeholdersAreWords() {
        block(5).put("text", "{name}");
        accepted().set(0, "I don't like {name}.");
        this.build.put("leftOver", 2);
        assertThat(errors()).isEmpty();
        accepted().set(0, "I don't like {country}.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/accepted/0", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    /** Cada variante de pronome da forma se monta com os blocos na mesma variante. */
    @Test
    void everyPronounVariantMustBeAssemblable() {
        ObjectNode form = MAPPER.createObjectNode();
        form.put("he", "I don't like cake.");
        form.put("she", "I don't like cookies.");
        form.put("they", "I hate cake.");
        accepted().set(0, form);
        List<ContentError> errors = errors();
        assertThat(errors)
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/accepted/0", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
        assertThat(errors.get(0).message()).contains("variante they");
    }

    @Test
    void blocksFollowThePronounVariant() {
        ObjectNode verb = MAPPER.createObjectNode();
        verb.put("he", "doesn't");
        verb.put("she", "doesn't");
        verb.put("they", "don't");
        block(1).set("text", verb);
        ObjectNode form = MAPPER.createObjectNode();
        form.put("he", "I doesn't like cake.");
        form.put("she", "I doesn't like cake.");
        form.put("they", "I don't like cake.");
        accepted().set(0, form);
        assertThat(errors()).isEmpty();
    }

    /** Bloco só de pontuação nunca entra na frase: o leftOver ficaria errado sem aviso. */
    @Test
    void aBlockWithoutAWordIsNotAssemblable() {
        block(5).put("text", "!");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/blocks/5/text", ContentRule.SENTENCE_NOT_ASSEMBLABLE));
    }

    @Test
    void aRepeatedBlockKeyIsDuplicateKey() {
        block(5).put("blockKey", "cake");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/blocks/3/blockKey",
                                "cake",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                S2,
                                this.at + "/blocks/5/blockKey",
                                "cake",
                                ContentRule.DUPLICATE_KEY));
    }

    @Test
    void oneBlockIsASchemaViolation() {
        ArrayNode blocks = (ArrayNode) this.build.get("blocks");
        while (blocks.size() > 1) {
            blocks.remove(blocks.size() - 1);
        }
        this.build.put("leftOver", 0);
        accepted().set(0, "I");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void thirteenBlocksIsASchemaViolation() {
        ArrayNode blocks = (ArrayNode) this.build.get("blocks");
        for (int i = 0; blocks.size() < 13; i++) {
            blocks.add(block(0).deepCopy().put("blockKey", "extra-" + i));
        }
        this.build.put("leftOver", 9);
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void sixAcceptedFormsIsASchemaViolation() {
        while (accepted().size() < 6) {
            accepted().add("I don't like cake.");
        }
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void theTextsFollowTheTextRules() {
        block(4).put("text", "{coffee}");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/blocks/4/text", ContentRule.UNKNOWN_PLACEHOLDER));
    }
}
