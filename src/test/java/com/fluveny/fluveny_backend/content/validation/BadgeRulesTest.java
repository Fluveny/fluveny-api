package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * O catálogo de Badges do {@code unit.json} (história 3.9, AD-9): a fixture {@code valid} tem o
 * {@code campus-explorer} ({@code UNIT_COMPLETED}, arte {@code badge-campus-explorer}). A CI
 * reprova regra desconhecida, {@code mediaKey} sem mídia, {@code badgeKey} repetido e mais de um
 * {@code UNIT_COMPLETED}.
 */
class BadgeRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final String UNIT = "units/unit-1/unit.json";

    private ObjectNode bundle;

    @BeforeEach
    void setUp() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
    }

    private ArrayNode badges() {
        return (ArrayNode) this.bundle.get("unit").get("badges");
    }

    private ObjectNode badge(int index) {
        return (ObjectNode) badges().get(index);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    @Test
    void theCatalogOfTheFixtureIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void aUnitWithoutCatalogIsValid() {
        ((ObjectNode) this.bundle.get("unit")).remove("badges");
        ((ObjectNode) this.bundle.get("media")).remove("badge-campus-explorer");
        assertThat(errors()).isEmpty();
    }

    @Test
    void anUnknownRuleIsASchemaViolation() {
        badge(0).putObject("rule").put("type", "FIRST_TRY_CORRECT_COUNT");
        assertThat(errors())
                .extracting(ContentError::file, ContentError::pointer, ContentError::rule)
                .containsExactly(tuple(UNIT, "/badges/0/rule/type", ContentRule.SCHEMA_VIOLATION));
    }

    @Test
    void aMissingFieldOrAnExtraFieldIsASchemaViolation() {
        badge(0).remove("criteria");
        badge(0).put("locked", true);
        assertThat(errors())
                .extracting(ContentError::rule)
                .containsOnly(ContentRule.SCHEMA_VIOLATION)
                .isNotEmpty();
    }

    @Test
    void aMediaKeyWithoutMediaIsMediaNotFound() {
        badge(0).put("mediaKey", "badge-unknown");
        // O pacote só traz a mídia que a Unidade usa.
        ((ObjectNode) this.bundle.get("media")).remove("badge-campus-explorer");
        assertThat(errors())
                .extracting(ContentError::file, ContentError::pointer, ContentError::rule)
                .containsExactly(tuple(UNIT, "/badges/0/mediaKey", ContentRule.MEDIA_NOT_FOUND));
    }

    @Test
    void theArtIsABundledImage() {
        ((ObjectNode) this.bundle.get("media").get("badge-campus-explorer")).put("kind", "video");
        assertThat(errors())
                .extracting(ContentError::file, ContentError::pointer, ContentError::rule)
                .containsExactly(
                        tuple(UNIT, "/badges/0/mediaKey", ContentRule.MEDIA_NOT_BUNDLED_IMAGE));
    }

    @Test
    void aRepeatedBadgeKeyIsADuplicateKey() {
        badges().add(badge(0).deepCopy());
        assertThat(errors())
                .extracting(ContentError::pointer, ContentError::rule)
                .contains(
                        tuple("/badges/0/badgeKey", ContentRule.DUPLICATE_KEY),
                        tuple("/badges/1/badgeKey", ContentRule.DUPLICATE_KEY));
    }

    @Test
    void twoUnitCompletedBadgesAreADuplicateBadgeRule() {
        badges().add(badge(0).deepCopy().put("badgeKey", "campus-hero"));
        assertThat(errors())
                .extracting(ContentError::file, ContentError::pointer, ContentError::rule)
                .containsExactly(
                        tuple(UNIT, "/badges/0/rule", ContentRule.DUPLICATE_BADGE_RULE),
                        tuple(UNIT, "/badges/1/rule", ContentRule.DUPLICATE_BADGE_RULE));
    }
}
