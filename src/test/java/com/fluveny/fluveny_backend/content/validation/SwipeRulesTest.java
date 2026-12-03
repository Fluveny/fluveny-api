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
 * As regras do Swipe (história 3.4): {@code itemKey} único na Atividade ({@code DUPLICATE_KEY}), no
 * formato da gramática {@code likes.<item>} (schema), e livre entre Swipes da Unidade (o mesmo item
 * é o mesmo gosto). O Swipe da fixture de fidelidade entra no fim do Estágio {@code s2-where-from}
 * da fixture {@code valid}.
 */
class SwipeRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private ObjectNode bundle;

    private ArrayNode activities;

    private ObjectNode swipe;

    private String at;

    @BeforeEach
    void addTheSwipe() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        this.activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        this.swipe = fixture();
        this.activities.add(this.swipe);
        this.at = "/activities/" + (this.activities.size() - 1);
    }

    private static ObjectNode fixture() throws Exception {
        try (InputStream in =
                SwipeRulesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/swipe-activity-full.json")) {
            return (ObjectNode) MAPPER.readTree(in);
        }
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ObjectNode item(int index) {
        return (ObjectNode) this.swipe.get("items").get(index);
    }

    @Test
    void theFullSwipeIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void aRepeatedItemKeyIsDuplicateKey() {
        item(1).put("itemKey", "coffee");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/items/0/itemKey",
                                "coffee",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                S2,
                                this.at + "/items/1/itemKey",
                                "coffee",
                                ContentRule.DUPLICATE_KEY));
    }

    /** O mesmo item em dois Swipes da Unidade é o mesmo gosto: não é chave repetida. */
    @Test
    void theSameItemKeyInTwoSwipesIsValid() throws Exception {
        ObjectNode other = fixture();
        other.put("activityKey", "s2-swipe-again");
        this.activities.add(other);
        assertThat(errors()).isEmpty();
    }

    /**
     * A exceção vale só dentro do Swipe: o {@code itemKey} {@code coffee} num Swipe e num Item da
     * Escolha da mesma Unidade não conflita, porque o do Swipe fica fora das chaves da Unidade.
     */
    @Test
    void aSwipeItemKeyDoesNotClashWithAChoiceItem() {
        choiceItem().put("itemKey", "coffee");
        assertThat(errors()).isEmpty();
    }

    /** Fora do Swipe, o {@code itemKey} repetido na Unidade segue {@code DUPLICATE_KEY}. */
    @Test
    void aRepeatedItemKeyOutsideTheSwipeIsStillDuplicateKey() {
        choiceItem().put("itemKey", "s1-greetings-hello");
        assertThat(errors())
                .extracting("key", "rule")
                .isNotEmpty()
                .containsOnly(tuple("s1-greetings-hello", ContentRule.DUPLICATE_KEY));
    }

    /** O Item da Escolha {@code s2-flags} da fixture {@code valid}. */
    private ObjectNode choiceItem() {
        return (ObjectNode) this.activities.get(0).get("items").get(0);
    }

    @Test
    void anItemKeyOutOfTheGrammarIsASchemaViolation() {
        item(3).put("itemKey", "orange-juice");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void anItemKeyAbove40CharactersIsASchemaViolation() {
        item(3).put("itemKey", "a".repeat(41));
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void aSwipeWithOneItemIsASchemaViolation() {
        ArrayNode items = (ArrayNode) this.swipe.get("items");
        while (items.size() > 1) {
            items.remove(items.size() - 1);
        }
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void aSwipeWithElevenItemsIsASchemaViolation() {
        ArrayNode items = (ArrayNode) this.swipe.get("items");
        for (int i = 0; items.size() < 11; i++) {
            items.add(item(0).deepCopy().put("itemKey", "food" + i));
        }
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void anImageOnTheCardIsASchemaViolation() {
        item(0).put("mediaKey", "coffee-photo");
        assertThat(errors())
                .extracting("rule")
                .contains(ContentRule.SCHEMA_VIOLATION)
                .doesNotContain(ContentRule.DUPLICATE_KEY);
    }

    @Test
    void theSentencesFollowTheTextRules() {
        item(0).put("likeSentence", "I like {coffee}.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/items/0/likeSentence", ContentRule.UNKNOWN_PLACEHOLDER));
    }
}
