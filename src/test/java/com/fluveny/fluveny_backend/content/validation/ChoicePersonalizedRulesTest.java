package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.SwipeFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * As regras da história 3.8 no conteúdo: a Escolha corrigida pelo gosto ({@code personalized} do
 * item, só no {@code vocab} e no {@code qa}, com o {@code correctOptionKey} de cada entrada entre
 * as opções) e o {@code scene} do Diálogo e da Fala. Parte da fixture {@code valid}.
 */
class ChoicePersonalizedRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final String S1 = "units/unit-1/stages/s1-meet-alex.json";

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private static final String ITEM = "/activities/0/items/0";

    private ObjectNode bundle;

    /** A Escolha {@code s2-flags}, com um {@code personalized} cujo gosto vale "japan". */
    private ObjectNode flags(String variant) throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        SwipeFixtures.addSwipe(this.bundle);
        ObjectNode activity =
                (ObjectNode) this.bundle.get("stages").get(1).get("activities").get(0);
        if (variant != null) {
            activity.put("variant", variant);
        }
        ((ObjectNode) activity.get("items").get(0))
                .putArray("personalized")
                .addObject()
                .put("whenLikes", "coffee")
                .put("correctOptionKey", "japan");
        return activity;
    }

    private static ArrayNode personalized(ObjectNode activity) {
        return (ArrayNode) activity.get("items").get(0).get("personalized");
    }

    private ObjectNode stage1Activity(int index) throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        return (ObjectNode) this.bundle.get("stages").get(0).get("activities").get(index);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    @Test
    void personalizedInVocabOrQaIsValid() throws Exception {
        for (String variant : java.util.Arrays.asList(null, "vocab", "qa")) {
            flags(variant);
            assertThat(errors()).as(String.valueOf(variant)).isEmpty();
        }
    }

    @Test
    void anEntryWithAnOptionOutsideTheItemIsMissingAcceptedAnswer() throws Exception {
        ObjectNode activity = flags("qa");
        personalized(activity).addObject().put("whenLikes", "tea").put("correctOptionKey", "both");

        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                ITEM + "/personalized/1/correctOptionKey",
                                "s2-flags-brazil",
                                ContentRule.MISSING_ACCEPTED_ANSWER));
    }

    @Test
    void personalizedOutsideVocabAndQaIsAVariantMismatch() throws Exception {
        ObjectNode activity = flags("guesswho");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                ITEM + "/personalized",
                                "s2-flags-brazil",
                                ContentRule.CHOICE_VARIANT_MISMATCH));

        activity = flags("truefalse");
        ((ObjectNode) this.bundle.get("media")).remove(List.of("flag-brazil", "flag-japan"));
        ObjectNode item = (ObjectNode) activity.get("items").get(0);
        ArrayNode options = item.putArray("options");
        options.addObject().put("optionKey", "true").put("text", "True");
        options.addObject().put("optionKey", "false").put("text", "False");
        item.put("correctOptionKey", "true");
        personalized(activity).get(0).asObject().put("correctOptionKey", "false");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(ITEM + "/personalized", ContentRule.CHOICE_VARIANT_MISMATCH));
    }

    @Test
    void anEmptyListAnEntryWithoutWhenLikesOrABadItemKeyAreSchemaViolations() throws Exception {
        ObjectNode activity = flags("qa");
        personalized(activity).get(0).asObject().remove("whenLikes");
        personalized(activity)
                .addObject()
                .put("whenLikes", "Coffee")
                .put("correctOptionKey", "japan");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(
                        tuple(ITEM + "/personalized/0/whenLikes", ContentRule.SCHEMA_VIOLATION),
                        tuple(ITEM + "/personalized/1/whenLikes", ContentRule.SCHEMA_VIOLATION));

        activity = flags("qa");
        ((ObjectNode) activity.get("items").get(0)).putArray("personalized");
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactly(tuple(ITEM + "/personalized", ContentRule.SCHEMA_VIOLATION));
    }

    @Test
    void theDialogueAndTheSpeechAcceptEveryScene() throws Exception {
        for (String scene : List.of("room", "office", "cafe", "board")) {
            stage1Activity(1).put("scene", scene);
            assertThat(errors()).as("dialogue " + scene).isEmpty();
            stage1Activity(4).put("scene", scene);
            assertThat(errors()).as("speech " + scene).isEmpty();
        }
    }

    @Test
    void anUnknownSceneIsASchemaViolation() throws Exception {
        stage1Activity(1).put("scene", "beach");
        assertThat(errors())
                .extracting("file", "pointer", "rule")
                .containsExactly(tuple(S1, "/activities/1/scene", ContentRule.SCHEMA_VIOLATION));

        stage1Activity(4).put("scene", "campus");
        assertThat(errors())
                .extracting("file", "pointer", "rule")
                .containsExactly(tuple(S1, "/activities/4/scene", ContentRule.SCHEMA_VIOLATION));
    }
}
