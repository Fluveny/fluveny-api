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
 * As regras das lacunas com as escolhas do aluno (história 3.7): só {@code
 * items[].personalized[].accepted} usa {@code {avatar.*}} e {@code {likes.*}} ({@code
 * CHOICE_PLACEHOLDER_IN_TARGET}); a entrada sem {@code whenLikes} usa ao menos um ({@code
 * PERSONALIZED_WITHOUT_CHOICE}); a entrada sem escolha está no banco ({@code
 * MISSING_ACCEPTED_ANSWER}). A ficha do exemplo da spec e a Resposta Livre da fixture de fidelidade
 * entram no fim do Estágio {@code s2-where-from} da fixture {@code valid}.
 */
class GapsChoiceRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private static final String KEY = "s4-profile";

    private static final String FREE_KEY = "s4-about-you";

    /** A ficha do exemplo da spec (Estágio 4). */
    private static final String PROFILE =
            """
            { "activityKey": "s4-profile", "type": "gaps", "profile": true,
              "title": "Student profile", "mode": "bank",
              "lines": ["My name is ___.", "My hair is ___.", "My eyes are ___.", "I like ___."],
              "bank": [{"wordKey": "me", "text": "{name}"}, {"wordKey": "alex", "text": "Alex"},
                       {"wordKey": "curly", "text": "curly"},
                       {"wordKey": "straight", "text": "straight"},
                       {"wordKey": "brown", "text": "brown"}, {"wordKey": "blue", "text": "blue"},
                       {"wordKey": "coffee", "text": "coffee"}, {"wordKey": "tea", "text": "tea"}],
              "items": [
                {"itemKey": "name", "accepted": ["{name}"]},
                {"itemKey": "hair", "accepted": ["curly", "straight"],
                 "personalized": [{"accepted": "{avatar.hair}"}]},
                {"itemKey": "eyes", "accepted": ["brown", "blue"],
                 "personalized": [{"accepted": "{avatar.eyes}"}]},
                {"itemKey": "like", "accepted": ["coffee", "tea"],
                 "personalized": [{"whenLikes": "coffee", "accepted": "coffee"},
                                  {"whenLikes": "tea", "accepted": "tea"}]}],
              "xp": 20 }
            """;

    private ObjectNode bundle;

    private ObjectNode gaps;

    private ObjectNode free;

    private String at;

    private String freeAt;

    @BeforeEach
    void addTheProfileAndTheFreeAnswer() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        SwipeFixtures.addSwipe(this.bundle);
        ArrayNode activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        this.gaps = (ObjectNode) MAPPER.readTree(PROFILE);
        activities.add(this.gaps);
        this.at = "/activities/" + (activities.size() - 1);
        try (InputStream in =
                GapsChoiceRulesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/free-activity-full.json")) {
            this.free = (ObjectNode) MAPPER.readTree(in);
        }
        this.free.put("activityKey", FREE_KEY);
        for (var item : this.free.get("extraHelp").get("items")) {
            ((ObjectNode) item).put("itemKey", FREE_KEY + "-" + item.get("itemKey").asString());
        }
        activities.add(this.free);
        this.freeAt = "/activities/" + (activities.size() - 1);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ObjectNode item(int index) {
        return (ObjectNode) this.gaps.get("items").get(index);
    }

    private ObjectNode extraHelpItem(int index) {
        return (ObjectNode) this.free.get("extraHelp").get("items").get(index);
    }

    @Test
    void theProfileAndTheFreeAnswerWithPersonalizedAreValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void aChoicePlaceholderInTheFallbackIsRejected() {
        ((ArrayNode) item(1).get("accepted")).set(1, "{avatar.hair}");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/items/1/accepted/1",
                                KEY,
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    @Test
    void aChoicePlaceholderInALineVariantIsRejectedAtTheVariant() {
        ObjectNode line = MAPPER.createObjectNode();
        ((ArrayNode) this.gaps.get("lines")).set(3, line);
        line.put("he", "I like ___.");
        line.put("she", "I like ___ and {likes.tea}.");
        line.put("they", "I like ___.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/lines/3/she", ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    @Test
    void choicePlaceholdersInTheTitlePromptBankAndJustificationAreRejected() {
        this.gaps.put("title", "Profile of {avatar.hair} hair");
        this.gaps.put("prompt", "Do you like {likes.tea}?");
        ((ObjectNode) this.gaps.get("bank").get(2)).put("text", "{avatar.hair}");
        item(1).put("justification", "Your hair is {avatar.hair}.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactlyInAnyOrder(
                        tuple(this.at + "/title", ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(this.at + "/prompt", ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(this.at + "/bank/2/text", ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(
                                this.at + "/items/1/justification",
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    /** O nome e o país seguem valendo na reserva: o App os troca pelos tokens. */
    @Test
    void nameAndCountryInTheFallbackAreValid() {
        assertThat(item(0).get("accepted").get(0).asString()).isEqualTo("{name}");
        assertThat(errors()).isEmpty();
    }

    @Test
    void anEntryWithoutWhenLikesNorChoiceIsRejected() {
        ((ArrayNode) item(1).get("personalized")).addObject().put("accepted", "curly");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/items/1/personalized/1/accepted",
                                "hair",
                                ContentRule.PERSONALIZED_WITHOUT_CHOICE));
    }

    @Test
    void aLikedItemOutOfTheBankIsRejected() {
        ((ArrayNode) item(3).get("personalized"))
                .addObject()
                .put("whenLikes", "juice")
                .put("accepted", "juice");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/items/3/personalized/2/accepted",
                                "like",
                                ContentRule.MISSING_ACCEPTED_ANSWER));
    }

    /** O valor do avatar depende do Aluno: a entrada com escolha não é conferida contra o banco. */
    @Test
    void anAvatarEntryIsNotCheckedAgainstTheBank() {
        item(2).set(
                        "personalized",
                        MAPPER.createArrayNode()
                                .add(MAPPER.createObjectNode().put("accepted", "{avatar.height}")));
        assertThat(errors()).isEmpty();
    }

    /**
     * O banco é conferido variante a variante: a variante sem escolha conta mesmo que outra
     * variante da mesma entrada tenha escolha.
     */
    @Test
    void aVariantWithoutChoiceIsCheckedEvenIfAnotherHasOne() {
        ObjectNode accepted =
                MAPPER.createObjectNode()
                        .put("he", "{avatar.hair}")
                        .put("she", "juice")
                        .put("they", "coffee");
        ((ArrayNode) item(3).get("personalized"))
                .addObject()
                .put("whenLikes", "juice")
                .set("accepted", accepted);
        assertThat(errors())
                .extracting("pointer", "key", "rule", "message")
                .containsExactly(
                        tuple(
                                this.at + "/items/3/personalized/2/accepted",
                                "like",
                                ContentRule.MISSING_ACCEPTED_ANSWER,
                                "A resposta personalizada não está no banco (bank), na variante"
                                        + " she."));
    }

    /** A ficha do perfil é só de banco. */
    @Test
    void aProfileInTheTypedModeIsRejectedAtProfile() {
        this.gaps.put("mode", "typed");
        this.gaps.remove("bank");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(tuple(this.at + "/profile", KEY, ContentRule.BANK_MODE_MISMATCH));
        this.gaps.put("profile", false);
        assertThat(errors()).isEmpty();
    }

    @Test
    void theTypedModeDoesNotCheckTheBank() {
        this.gaps.remove("profile");
        this.gaps.put("mode", "typed");
        this.gaps.remove("bank");
        ((ArrayNode) item(3).get("personalized"))
                .addObject()
                .put("whenLikes", "juice")
                .put("accepted", "juice");
        // O {name} do typed é o token digitado; nada mais muda.
        assertThat(errors()).isEmpty();
    }

    @Test
    void theExtraHelpFollowsTheSameRules() {
        ((ArrayNode) extraHelpItem(0).get("accepted")).set(1, "{avatar.hair}");
        ((ArrayNode) extraHelpItem(1).get("personalized")).addObject().put("accepted", "at");
        ((ArrayNode) extraHelpItem(1).get("personalized"))
                .addObject()
                .put("whenLikes", "tea")
                .put("accepted", "near");
        ((ObjectNode) this.free.get("extraHelp").get("bank").get(2)).put("text", "{likes.coffee}");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactlyInAnyOrder(
                        tuple(
                                this.freeAt + "/extraHelp/items/0/accepted/1",
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(
                                this.freeAt + "/extraHelp/bank/2/text",
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(
                                this.freeAt + "/extraHelp/items/1/personalized/2/accepted",
                                ContentRule.PERSONALIZED_WITHOUT_CHOICE),
                        tuple(
                                this.freeAt + "/extraHelp/items/1/personalized/2/accepted",
                                ContentRule.MISSING_ACCEPTED_ANSWER),
                        tuple(
                                this.freeAt + "/extraHelp/items/1/personalized/3/accepted",
                                ContentRule.MISSING_ACCEPTED_ANSWER));
    }
}
