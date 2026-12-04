package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.BadgeCatalogFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
        badge(0).putObject("rule").put("type", "FASTEST_LEARNER");
        assertThat(errors())
                .isNotEmpty()
                .allSatisfy(error -> {
                    assertThat(error.file()).isEqualTo(UNIT);
                    assertThat(error.pointer()).startsWith("/badges/0/rule");
                    assertThat(error.rule()).isEqualTo(ContentRule.SCHEMA_VIOLATION);
                });
    }

    // História 3.15: a lista fechada inteira da AD-9.

    @Test
    void everyRuleTypeOfTheSpineIsValid() {
        BadgeCatalogFixture.withSpineCatalog(this.bundle);
        badges().addObject()
                .put("badgeKey", "flawless-one")
                .put("name", "Flawless Stage 1")
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", "Finish stage 1 with no mistakes on the first try.")
                .putObject("rule")
                .put("type", "STAGE_WITHOUT_FIRST_TRY_ERROR")
                .put("stageKey", "s1-meet-alex");
        assertThat(errors()).isEmpty();
    }

    @Test
    void aRuleWithoutItsParameterOrWithAnotherRulesParameterIsASchemaViolation() {
        BadgeCatalogFixture.withSpineCatalog(this.bundle);
        ((ObjectNode) badge(1).get("rule")).remove("stageKey");
        ((ObjectNode) badge(2).get("rule")).remove("n");
        ((ObjectNode) badge(3).get("rule")).put("n", 0);
        ((ObjectNode) badge(0).get("rule")).put("n", 1);
        assertThat(errors())
                .isNotEmpty()
                .allSatisfy(
                        error -> assertThat(error.rule()).isEqualTo(ContentRule.SCHEMA_VIOLATION))
                .extracting(error -> error.pointer().substring(0, "/badges/0".length()))
                .contains("/badges/0", "/badges/1", "/badges/2", "/badges/3");
    }

    @Test
    void aStageKeyOutsideTheUnitIsBadgeStageNotFound() {
        BadgeCatalogFixture.withSpineCatalog(this.bundle);
        ((ObjectNode) badge(1).get("rule")).put("stageKey", "s9-nowhere");
        badges().addObject()
                .put("badgeKey", "flawless-nowhere")
                .put("name", "Flawless")
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", "Finish a stage with no mistakes on the first try.")
                .putObject("rule")
                .put("type", "STAGE_WITHOUT_FIRST_TRY_ERROR")
                .put("stageKey", "s8-nowhere");
        assertThat(errors())
                .extracting(ContentError::file, ContentError::pointer, ContentError::rule)
                .containsExactly(
                        tuple(UNIT, "/badges/1/rule/stageKey", ContentRule.BADGE_STAGE_NOT_FOUND),
                        tuple(UNIT, "/badges/6/rule/stageKey", ContentRule.BADGE_STAGE_NOT_FOUND));
    }

    @Test
    void aBadgeKeyRepeatedInAnotherUnitIsADuplicateKey(@TempDir Path root) throws Exception {
        Path valid =
                Path.of(ContentValidatorTest.class.getResource("/content-fixtures/valid").toURI());
        copy(valid, root);
        copy(valid.resolve("units/unit-1"), root.resolve("units/unit-2"));
        Path unitTwo = root.resolve("units/unit-2/unit.json");
        Files.writeString(
                unitTwo,
                Files.readString(unitTwo)
                        .replace("\"unitKey\": \"unit-1\"", "\"unitKey\": \"unit-2\"")
                        .replace("\"order\": 1", "\"order\": 2"));
        assertThat(VALIDATOR.validate(root))
                .filteredOn(error -> error.rule() == ContentRule.DUPLICATE_KEY)
                .extracting(ContentError::file, ContentError::pointer)
                .containsExactlyInAnyOrder(
                        tuple("units/unit-1/unit.json", "/badges/0/badgeKey"),
                        tuple("units/unit-2/unit.json", "/badges/0/badgeKey"));
    }

    private static void copy(Path from, Path to) throws Exception {
        try (Stream<Path> paths = Files.walk(from)) {
            for (Path path : paths.toList()) {
                Path target = to.resolve(from.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else if (!Files.exists(target)) {
                    Files.copy(path, target);
                }
            }
        }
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
