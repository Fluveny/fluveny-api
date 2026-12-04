package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.SwipeFixtures;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * As regras do Diagrama de Venn (história 3.11): {@code swipeItemKey} único na Atividade ({@code
 * DUPLICATE_KEY}) e apontando para um cartão de Swipe da Unidade ({@code UNKNOWN_SWIPE_ITEM}), e
 * {@code itemKey} único na Unidade. O Venn da fixture de fidelidade (coffee, tea, cake e sandwich)
 * entra no fim do Estágio {@code s2-where-from} da fixture {@code valid}, com o Swipe de teste no
 * Estágio 1.
 */
class VennRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private ObjectNode bundle;

    private ArrayNode activities;

    private ObjectNode venn;

    private String at;

    @BeforeEach
    void addTheVenn() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        SwipeFixtures.addSwipe(this.bundle);
        this.activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        this.venn = fixture("venn-activity-full.json");
        this.activities.add(this.venn);
        this.at = "/activities/" + (this.activities.size() - 1);
    }

    private static ObjectNode fixture(String name) throws Exception {
        try (InputStream in =
                VennRulesTest.class.getResourceAsStream("/content-fixtures/activities/" + name)) {
            return (ObjectNode) MAPPER.readTree(in);
        }
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ObjectNode item(int index) {
        return (ObjectNode) this.venn.get("items").get(index);
    }

    @Test
    void theFullVennIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void theMinimalVennIsValid() throws Exception {
        this.activities.set(this.activities.size() - 1, fixture("venn-activity-minimal.json"));
        assertThat(errors()).isEmpty();
    }

    /** Matriz: dois itens com o mesmo gosto do Swipe. */
    @Test
    void aRepeatedSwipeItemKeyIsDuplicateKey() {
        item(3).put("swipeItemKey", "coffee");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/items/0/swipeItemKey",
                                "s3-venn-diagram-coffee",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                S2,
                                this.at + "/items/3/swipeItemKey",
                                "s3-venn-diagram-sandwich",
                                ContentRule.DUPLICATE_KEY));
    }

    /** Matriz: gosto que nenhum Swipe da Unidade tem. */
    @Test
    void aSwipeItemKeyOutsideTheSwipeIsUnknownSwipeItem() {
        item(1).put("swipeItemKey", "pizza");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/items/1/swipeItemKey",
                                "s3-venn-diagram-tea",
                                ContentRule.UNKNOWN_SWIPE_ITEM));
    }

    @Test
    void withoutAnySwipeEveryItemIsUnknown() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        ((ArrayNode) this.bundle.get("stages").get(1).get("activities")).add(this.venn);
        assertThat(errors())
                .extracting("rule")
                .containsExactly(
                        ContentRule.UNKNOWN_SWIPE_ITEM,
                        ContentRule.UNKNOWN_SWIPE_ITEM,
                        ContentRule.UNKNOWN_SWIPE_ITEM,
                        ContentRule.UNKNOWN_SWIPE_ITEM);
    }

    /** O {@code itemKey} do item é chave da Unidade, como o da Escolha. */
    @Test
    void theItemKeyIsUniqueInTheUnit() {
        item(1).put("itemKey", "s3-venn-diagram-coffee");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/items/0/itemKey",
                                "s3-venn-diagram-coffee",
                                ContentRule.DUPLICATE_KEY),
                        tuple(
                                this.at + "/items/1/itemKey",
                                "s3-venn-diagram-coffee",
                                ContentRule.DUPLICATE_KEY));
    }

    /** Sem o gosto de Alex não há resposta certa: o validador aponta o campo que falta. */
    @Test
    void withoutAlexLikesIsMissingAcceptedAnswer() {
        item(0).remove("alexLikes");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/items/0/alexLikes",
                                "s3-venn-diagram-coffee",
                                ContentRule.MISSING_ACCEPTED_ANSWER));
    }

    @Test
    void aMissingSentenceIsASchemaViolation() {
        ((ObjectNode) item(0).get("sentences")).remove("neither");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void oneItemIsASchemaViolation() {
        ArrayNode items = (ArrayNode) this.venn.get("items");
        while (items.size() > 1) {
            items.remove(items.size() - 1);
        }
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void nineItemsIsASchemaViolation() {
        ArrayNode items = (ArrayNode) this.venn.get("items");
        for (int i = 0; items.size() < 9; i++) {
            items.add(item(0).deepCopy().put("itemKey", "extra-" + i).put("swipeItemKey", "x" + i));
        }
        assertThat(errors()).extracting("rule").contains(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void aSwipeItemKeyOutOfFormatIsASchemaViolation() {
        item(0).put("swipeItemKey", "orange-juice");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void theTextsFollowTheTextRules() {
        ((ObjectNode) item(2).get("sentences")).put("alex", "{coffee} likes cake.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/items/2/sentences/alex",
                                ContentRule.UNKNOWN_PLACEHOLDER));
    }
}
