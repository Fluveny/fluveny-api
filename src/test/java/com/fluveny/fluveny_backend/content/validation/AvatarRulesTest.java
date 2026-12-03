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
 * As regras do Avatar (história 3.2): {@code field} único na Atividade e {@code value} único na
 * feature ({@code DUPLICATE_KEY}), a frase de cada feature com o próprio {@code {avatar.<field>}} e
 * nenhum outro, e só placeholders do avatar das features da Atividade no título, nos rótulos e no
 * parágrafo ({@code AVATAR_PLACEHOLDER_MISMATCH}), e a gramática fechada {@code
 * avatar.(skinTone|height|hair|eyes)}. O Avatar da fixture de fidelidade entra no fim do Estágio
 * {@code s2-where-from} da fixture {@code valid}.
 */
class AvatarRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private ObjectNode bundle;

    private ObjectNode avatar;

    private String at;

    @BeforeEach
    void addTheAvatar() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        ArrayNode activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        try (InputStream in =
                AvatarRulesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/avatar-activity-full.json")) {
            this.avatar = (ObjectNode) MAPPER.readTree(in);
        }
        activities.add(this.avatar);
        this.at = "/activities/" + (activities.size() - 1);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ObjectNode feature(int index) {
        return (ObjectNode) this.avatar.get("features").get(index);
    }

    @Test
    void theFullAvatarIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void aRepeatedFieldIsDuplicateKey() {
        feature(1).put("field", "skinTone").put("sentence", "I am {avatar.skinTone}.");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/features/0/field",
                                "skinTone",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                S2,
                                this.at + "/features/1/field",
                                "skinTone",
                                ContentRule.DUPLICATE_KEY),
                        // O parágrafo usa a altura, que a Atividade deixou de ter.
                        tuple(
                                S2,
                                this.at + "/paragraph/text",
                                "s2-avatar",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void aRepeatedValueInTheFeatureIsDuplicateKey() {
        ((ObjectNode) feature(2).get("options").get(1)).put("value", "short and black");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/features/2/options/0/value",
                                "short and black",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                this.at + "/features/2/options/1/value",
                                "short and black",
                                ContentRule.DUPLICATE_KEY));
    }

    @Test
    void theSameValueInTwoFeaturesIsValid() {
        // "brown" está no tom de pele e nos olhos.
        assertThat(errors()).isEmpty();
    }

    @Test
    void aSentenceWithoutItsOwnPlaceholderIsAMismatch() {
        feature(2).put("sentence", "I have nice hair.");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/features/2/sentence",
                                "hair",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void everyPronounVariantNeedsItsOwnPlaceholder() {
        ((ObjectNode) feature(3).get("sentence")).put("she", "Her eyes are pretty.");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/features/3/sentence/she",
                                "eyes",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void aSentenceWithAnotherFeaturesPlaceholderIsAMismatch() {
        // O App mostra a frase com a escolha da feature, antes das outras: {avatar.eyes} sairia
        // cru.
        feature(2).put("sentence", "My hair is {avatar.hair} and my eyes are {avatar.eyes}.");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/features/2/sentence",
                                "hair",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void theTitleLabelsAndParagraphTitleOnlyUseTheFieldsOfTheActivity() {
        ArrayNode features = (ArrayNode) this.avatar.get("features");
        features.remove(3);
        this.avatar.put("title", "Build your avatar with {avatar.eyes} eyes");
        feature(0).put("label", "Skin tone · Not {avatar.eyes}");
        ((ObjectNode) this.avatar.get("paragraph")).put("title", "Your {avatar.eyes} eyes");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactlyInAnyOrder(
                        tuple(
                                this.at + "/features/0/label",
                                "skinTone",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH),
                        tuple(
                                this.at + "/title",
                                "s2-avatar",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH),
                        tuple(
                                this.at + "/paragraph/title",
                                "s2-avatar",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH),
                        tuple(
                                this.at + "/paragraph/text",
                                "s2-avatar",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void theParagraphOnlyUsesTheFieldsOfTheActivity() {
        ArrayNode features = (ArrayNode) this.avatar.get("features");
        features.remove(3);
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/paragraph/text",
                                "s2-avatar",
                                ContentRule.AVATAR_PLACEHOLDER_MISMATCH));
    }

    @Test
    void aPlaceholderOutOfTheGrammarIsUnknown() {
        feature(2).put("sentence", "My hair is {avatar.hair} and my nose is {avatar.nose}.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/features/2/sentence", ContentRule.UNKNOWN_PLACEHOLDER));
    }

    @Test
    void aValueOutOfTheFormatIsASchemaViolation() {
        ((ObjectNode) feature(2).get("options").get(1)).put("value", "Curly");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void aFeatureWithOneOptionIsASchemaViolation() {
        ((ArrayNode) feature(2).get("options")).remove(2);
        ((ArrayNode) feature(2).get("options")).remove(1);
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }
}
