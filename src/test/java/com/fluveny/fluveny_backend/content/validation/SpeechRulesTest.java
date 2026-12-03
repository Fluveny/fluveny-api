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
 * As regras da Fala com escolhas anteriores (história 3.6): o {@code target} é a reserva, sem
 * {@code {avatar.*}} nem {@code {likes.*}} ({@code CHOICE_PLACEHOLDER_IN_TARGET}); cada frase
 * personalizada tem palavra fora dos placeholders ({@code MISSING_SPEECH_WORD}); os textos de
 * {@code expressions} passam pelo verificador de texto de sempre. A Fala da fixture de fidelidade
 * entra no fim do Estágio {@code s2-where-from} da fixture {@code valid}.
 */
class SpeechRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private static final String KEY = "s2-receptionist";

    private ObjectNode bundle;

    private ObjectNode speech;

    private String at;

    @BeforeEach
    void addTheSpeech() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        SwipeFixtures.addSwipe(this.bundle);
        ArrayNode activities = (ArrayNode) this.bundle.get("stages").get(1).get("activities");
        try (InputStream in =
                SpeechRulesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/speech-activity-full.json")) {
            this.speech = (ObjectNode) MAPPER.readTree(in);
        }
        this.speech.put("activityKey", KEY);
        activities.add(this.speech);
        this.at = "/activities/" + (activities.size() - 1);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    private ObjectNode personalized(int index) {
        return (ObjectNode) this.speech.get("personalized").get(index);
    }

    @Test
    void theFullSpeechIsValid() {
        assertThat(errors()).isEmpty();
    }

    @Test
    void anAvatarPlaceholderInTheTargetIsRejected() {
        this.speech.put("target", "My hair is {avatar.hair}.");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                this.at + "/target",
                                KEY,
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    @Test
    void aLikesPlaceholderInATargetVariantIsRejectedAtTheVariant() {
        ObjectNode target = (ObjectNode) this.speech.get("target");
        target.put("she", "Hi Alex, I'm {name}. I like {likes.coffee}. She is my friend.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(this.at + "/target/she", ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    /** O nome e o país seguem valendo no target: o App os troca pelos tokens. */
    @Test
    void nameAndCountryInTheTargetAreValid() {
        this.speech.put("target", "I'm {name} from {country}.");
        assertThat(errors()).isEmpty();
    }

    /** As escolhas valem nas alternativas: elas não são exibidas. */
    @Test
    void choicesInAnAlternativeAreValid() {
        ((ArrayNode) this.speech.get("alternatives")).add("My hair is {avatar.hair}.");
        assertThat(errors()).isEmpty();
    }

    @Test
    void aPersonalizedSentenceWithOnlyAPlaceholderIsMissingSpeechWord() {
        personalized(1).put("target", "{avatar.hair}");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/personalized/1/target",
                                KEY,
                                ContentRule.MISSING_SPEECH_WORD));
    }

    @Test
    void anUnknownPlaceholderInAPersonalizedSentenceIsRejected() {
        personalized(1).put("target", "I like {likes.coffee.big}.");
        assertThat(errors()).extracting("rule").contains(ContentRule.UNKNOWN_PLACEHOLDER);
    }

    @Test
    void anExpressionWithAnUnknownKeyIsInvalidMarkup() {
        ((ArrayNode) this.speech.get("expressions")).add("[[please|nope]]");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(tuple(this.at + "/expressions/2", ContentRule.INVALID_MARKUP));
    }

    @Test
    void aListenerOutOfTheFormatIsASchemaViolation() {
        this.speech.put("listener", "The Receptionist");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void aWhenLikesOutOfTheItemKeyFormatIsASchemaViolation() {
        personalized(1).put("whenLikes", "orange-juice");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void anEmptyPersonalizedListIsASchemaViolation() {
        this.speech.set("personalized", MAPPER.createArrayNode());
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void sevenExpressionsIsASchemaViolation() {
        ArrayNode expressions = (ArrayNode) this.speech.get("expressions");
        while (expressions.size() < 7) {
            expressions.add("Please.");
        }
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    @Test
    void anUnknownFieldInAPersonalizedEntryIsASchemaViolation() {
        personalized(0).put("when", "coffee");
        assertThat(errors()).extracting("rule").containsOnly(ContentRule.SCHEMA_VIOLATION);
    }

    /** O title, o prompt e as expressions são exibidos e não têm reserva: sem escolhas. */
    @Test
    void choicesInTheTitlePromptAndExpressionsAreRejectedAtEachText() {
        this.speech.put("title", "Your {avatar.hair} hair");
        this.speech
                .putObject("prompt")
                .put("he", "Tell him.")
                .put("she", "Tell her about {likes.coffee}.")
                .put("they", "Tell them.");
        ((ArrayNode) this.speech.get("expressions")).add("I like {likes.tea}.");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactlyInAnyOrder(
                        tuple(this.at + "/title", KEY, ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(
                                this.at + "/prompt/she",
                                KEY,
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET),
                        tuple(
                                this.at + "/expressions/2",
                                KEY,
                                ContentRule.CHOICE_PLACEHOLDER_IN_TARGET));
    }

    /** Placeholder fora da gramática é só UNKNOWN_PLACEHOLDER, sem a regra da 3.6 por cima. */
    @Test
    void anUnknownChoicePlaceholderInTheTargetIsOnlyUnknownPlaceholder() {
        this.speech.put("target", "My {avatar.nose} is small and I like {likes.orange-juice}.");
        assertThat(errors())
                .extracting("rule")
                .isNotEmpty()
                .containsOnly(ContentRule.UNKNOWN_PLACEHOLDER);
    }

    @Test
    void aPersonalizedSentenceWithoutChoiceNorWhenLikesIsRejected() {
        personalized(0).put("target", "Hi Alex, I'm {name}.");
        assertThat(errors())
                .extracting("pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/personalized/0/target",
                                KEY,
                                ContentRule.PERSONALIZED_WITHOUT_CHOICE));
    }

    /** Basta uma variante sem escolha para a entrada se aplicar sempre àquele pronome. */
    @Test
    void aPersonalizedVariantWithoutChoiceIsRejectedAtTheVariant() {
        ((ObjectNode) personalized(0).get("target")).put("he", "Hi Alex. He is my friend.");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(
                                this.at + "/personalized/0/target/he",
                                ContentRule.PERSONALIZED_WITHOUT_CHOICE));
    }

    /** Com whenLikes, a entrada sem placeholder de escolha vale (o pedido "Coffee, please."). */
    @Test
    void aPersonalizedSentenceWithWhenLikesNeedsNoPlaceholder() {
        assertThat(personalized(1).get("target").asString()).isEqualTo("Coffee, please.");
        assertThat(errors()).isEmpty();
    }

    /** Placeholder de escolha fora da gramática não conta como escolha. */
    @Test
    void anUnknownChoicePlaceholderDoesNotCountAsAChoice() {
        personalized(0).put("target", "My {avatar.nose} is small.");
        assertThat(errors())
                .extracting("rule")
                .containsExactlyInAnyOrder(
                        ContentRule.UNKNOWN_PLACEHOLDER, ContentRule.PERSONALIZED_WITHOUT_CHOICE);
    }
}
