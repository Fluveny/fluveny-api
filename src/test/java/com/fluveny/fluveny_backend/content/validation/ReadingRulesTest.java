package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * As regras da Leitura (história 3.3): exatamente uma forma e {@code signature} só com {@code
 * paragraphs} ({@code READING_SHAPE_MISMATCH}), {@code alt} obrigatório no cartaz (schema), mídia
 * do cartaz como imagem bundled ({@code MEDIA_NOT_BUNDLED_IMAGE}), {@code posterKey} e {@code
 * entryKey} únicos na lista ({@code DUPLICATE_KEY}) e expressão existente ({@code INVALID_MARKUP}).
 * A Leitura de uma fixture de fidelidade entra no fim do Estágio {@code s2-where-from} da fixture
 * {@code valid}.
 */
class ReadingRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private ObjectNode bundle;

    private ObjectNode reading;

    private String at;

    /** O pacote {@code valid} com a Leitura da fixture {@code reading-activity-<name>.json}. */
    private ObjectNode add(String name) throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        ArrayNode activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        try (InputStream in =
                ReadingRulesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/reading-activity-" + name + ".json")) {
            this.reading = (ObjectNode) MAPPER.readTree(in);
        }
        activities.add(this.reading);
        this.at = "/activities/" + (activities.size() - 1);
        if ("posters".equals(name)) {
            bundledImage("test-person");
        }
        return this.reading;
    }

    private void bundledImage(String mediaKey) {
        ((ObjectNode) this.bundle.get("media"))
                .putObject(mediaKey)
                .put("kind", "image")
                .put("source", "bundled");
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    @Test
    void everyShapeOfTheFixturesIsValid() throws Exception {
        for (String name : List.of("full", "minimal", "posters", "dictionary")) {
            add(name);
            assertThat(errors()).as(name).isEmpty();
        }
    }

    @Test
    void twoShapesAreAMismatch() throws Exception {
        add("dictionary").set("paragraphs", MAPPER.createArrayNode().add("Dear Diary."));
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(tuple(S2, this.at, "s4-jobs", ContentRule.READING_SHAPE_MISMATCH));
    }

    @Test
    void noShapeIsAMismatch() throws Exception {
        add("minimal").remove("paragraphs");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(tuple(S2, this.at, "s2-note", ContentRule.READING_SHAPE_MISMATCH));
    }

    @Test
    void aSignatureOnPostersIsAMismatch() throws Exception {
        add("posters").put("signature", "Alex");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/signature",
                                "s4-posters",
                                ContentRule.READING_SHAPE_MISMATCH));
    }

    @Test
    void aPosterWithoutAltIsASchemaViolation() throws Exception {
        ((ObjectNode) add("posters").get("posters").get(0)).remove("alt");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(tuple(this.at + "/posters/0/alt", ContentRule.SCHEMA_VIOLATION));
    }

    @Test
    void posterMediaMustBeABundledImage() throws Exception {
        for (String[] media :
                List.of(new String[] {"image", "remote"}, new String[] {"video", "bundled"})) {
            add("posters");
            ObjectNode entry = ((ObjectNode) this.bundle.get("media")).putObject("test-person");
            entry.put("kind", media[0]).put("source", media[1]);
            if ("remote".equals(media[1])) {
                entry.put("url", "https://cdn.example.com/people/test.png");
            }
            assertThat(errors())
                    .as(String.join("/", media))
                    .extracting("file", "pointer", "key", "rule")
                    .containsExactly(
                            tuple(
                                    S2,
                                    this.at + "/posters/0/mediaKey",
                                    "test-person",
                                    ContentRule.MEDIA_NOT_BUNDLED_IMAGE),
                            tuple(
                                    S2,
                                    this.at + "/posters/1/mediaKey",
                                    "test-person",
                                    ContentRule.MEDIA_NOT_BUNDLED_IMAGE));
        }
    }

    @Test
    void posterMediaOutsideTheManifestIsMediaNotFound() throws Exception {
        ((ObjectNode) add("posters").get("posters").get(1)).put("mediaKey", "nobody");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/posters/1/mediaKey",
                                "nobody",
                                ContentRule.MEDIA_NOT_FOUND));
    }

    @Test
    void aRepeatedPosterKeyIsDuplicateKey() throws Exception {
        ((ObjectNode) add("posters").get("posters").get(1)).put("posterKey", "poster-ana");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/posters/0/posterKey",
                                "poster-ana",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                this.at + "/posters/1/posterKey",
                                "poster-ana",
                                ContentRule.DUPLICATE_KEY));
    }

    @Test
    void aRepeatedEntryKeyIsDuplicateKey() throws Exception {
        ((ObjectNode) add("dictionary").get("entries").get(1)).put("entryKey", "engineer");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/entries/0/entryKey",
                                "engineer",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                this.at + "/entries/1/entryKey",
                                "engineer",
                                ContentRule.DUPLICATE_KEY));
    }

    @Test
    void anUnknownExpressionIsInvalidMarkup() throws Exception {
        ((ArrayNode) add("minimal").get("paragraphs")).set(0, "Say [[hi|nao-existe]]!");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(tuple(this.at + "/paragraphs/0", ContentRule.INVALID_MARKUP));
    }

    @Test
    void tooManyExamplesInAnEntryAreASchemaViolation() throws Exception {
        ArrayNode examples = (ArrayNode) add("dictionary").get("entries").get(1).get("examples");
        examples.add("Two.").add("Three.").add("Four.").add("Five.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/entries/1/examples", ContentRule.SCHEMA_VIOLATION));
    }
}
