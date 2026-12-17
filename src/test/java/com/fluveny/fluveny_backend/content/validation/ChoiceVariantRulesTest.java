package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * As regras da Escolha por {@code variant} (história 3.1): a forma das opções de cada variante, o
 * {@code alt} de toda opção com imagem e a mídia da opção como imagem (bundled ou remote). Parte da
 * Escolha {@code s2-flags} da fixture {@code valid}.
 */
class ChoiceVariantRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private static final String ITEM = "/activities/0/items/0";

    private ObjectNode bundle;

    private ObjectNode flags() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        return (ObjectNode) this.bundle.get("stages").get(1).get("activities").get(0);
    }

    private static ArrayNode options(ObjectNode activity) {
        return (ArrayNode) activity.get("items").get(0).get("options");
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    /**
     * Troca as opções do item por {@code keys}, com o {@code text} igual à chave, e tira do pacote
     * as bandeiras, que ficariam sem uso.
     */
    private void trueFalse(ObjectNode activity, String... keys) {
        ((ObjectNode) this.bundle.get("media")).remove(List.of("flag-brazil", "flag-japan"));
        ObjectNode item = (ObjectNode) activity.get("items").get(0);
        ArrayNode options = item.putArray("options");
        for (String key : keys) {
            // O schema pede text ou mediaKey em toda opção.
            options.addObject().put("optionKey", key).put("text", key);
        }
        item.put("correctOptionKey", keys[0]);
    }

    @Test
    void aChoiceWithoutVariantIsVocabAndStaysValid() throws Exception {
        assertThat(flags().has("variant")).isFalse();
        assertThat(errors()).isEmpty();
    }

    @Test
    void qaAndVocabWithTextOptionsAreValid() throws Exception {
        for (String variant : List.of("qa", "vocab")) {
            flags().put("variant", variant);
            assertThat(errors()).as(variant).isEmpty();
        }
    }

    @Test
    void vocabAndQaNeedTextInEveryOption() throws Exception {
        for (String variant : List.of("qa", "vocab")) {
            ObjectNode activity = flags();
            activity.put("variant", variant);
            ((ObjectNode) options(activity).get(0)).remove("text");
            assertThat(errors())
                    .as(variant)
                    .extracting("file", "pointer", "key", "rule")
                    .containsExactly(
                            tuple(
                                    S2,
                                    ITEM + "/options/0",
                                    "brazil",
                                    ContentRule.CHOICE_VARIANT_MISMATCH));
        }
    }

    @Test
    void trueFalseWithTrueAndFalseInOrderIsValid() throws Exception {
        ObjectNode activity = flags();
        activity.put("variant", "truefalse");
        trueFalse(activity, "true", "false");
        assertThat(errors()).isEmpty();
    }

    @Test
    void trueFalseWithAnotherOptionOrOrderIsRejectedWithRuleAndPointer() throws Exception {
        for (String[] keys :
                List.of(
                        new String[] {"true", "maybe"},
                        new String[] {"false", "true"},
                        new String[] {"true", "false", "maybe"})) {
            ObjectNode activity = flags();
            activity.put("variant", "truefalse");
            trueFalse(activity, keys);
            assertThat(errors())
                    .as(String.join(",", keys))
                    .extracting("file", "pointer", "key", "rule")
                    .containsExactly(
                            tuple(
                                    S2,
                                    ITEM + "/options",
                                    "s2-flags-brazil",
                                    ContentRule.CHOICE_VARIANT_MISMATCH));
        }
    }

    @Test
    void guessWhoWithImagesAndAltIsValidEvenWithoutText() throws Exception {
        ObjectNode activity = flags();
        activity.put("variant", "guesswho");
        options(activity).forEach(option -> ((ObjectNode) option).remove("text"));
        assertThat(errors()).isEmpty();
    }

    @Test
    void guessWhoNeedsMediaInEveryOption() throws Exception {
        ObjectNode activity = flags();
        activity.put("variant", "guesswho");
        ObjectNode option = (ObjectNode) options(activity).get(1);
        option.remove("mediaKey");
        option.remove("alt");
        // A mídia que sobra no pacote sem uso é outra regra.
        ((ObjectNode) this.bundle.get("media")).remove("flag-japan");
        assertThat(errors())
                .extracting("file", "pointer", "key", "rule")
                .containsExactly(
                        tuple(
                                S2,
                                ITEM + "/options/1",
                                "japan",
                                ContentRule.CHOICE_VARIANT_MISMATCH));
    }

    @Test
    void everyOptionWithMediaNeedsAltInAnyVariant() throws Exception {
        for (String variant : List.of("vocab", "qa", "guesswho")) {
            ObjectNode activity = flags();
            activity.put("variant", variant);
            ((ObjectNode) options(activity).get(0)).remove("alt");
            assertThat(errors())
                    .as(variant)
                    .extracting("file", "pointer", "key", "rule")
                    .containsExactly(
                            tuple(S2, ITEM + "/options/0", "brazil", ContentRule.MISSING_ALT));
        }
    }

    @Test
    void aRemoteImageIsAcceptedOnAnOption() throws Exception {
        flags();
        ((ObjectNode) this.bundle.get("media"))
                .putObject("flag-brazil")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", "https://cdn.example.com/media/unit-1/flag-brazil-0a1b2c3d4e5f.png")
                .put("alt", "The flag of Brazil.");
        assertThat(errors()).isEmpty();
    }

    @Test
    void optionMediaMustBeAnImage() throws Exception {
        for (String[] media :
                List.of(new String[] {"video", "bundled"}, new String[] {"audio", "remote"})) {
            flags();
            ObjectNode entry = ((ObjectNode) this.bundle.get("media")).putObject("flag-brazil");
            entry.put("kind", media[0]).put("source", media[1]);
            if ("remote".equals(media[1])) {
                entry.put("url", "https://cdn.example.com/flags/brazil.png");
            }
            assertThat(errors())
                    .as(String.join("/", media))
                    .extracting("file", "pointer", "key", "rule")
                    .containsExactly(
                            tuple(
                                    S2,
                                    ITEM + "/options/0/mediaKey",
                                    "flag-brazil",
                                    ContentRule.MEDIA_NOT_IMAGE));
        }
    }

    @Test
    void anUnknownVariantAndAFifthOptionAreSchemaViolations() throws Exception {
        ObjectNode activity = flags();
        activity.put("variant", "maybe");
        for (String key : List.of("chile", "peru", "cuba")) {
            options(activity).addObject().put("optionKey", key).put("text", key);
        }
        assertThat(errors())
                .extracting("pointer", "rule")
                .containsExactlyInAnyOrder(
                        tuple("/activities/0/variant", ContentRule.SCHEMA_VIOLATION),
                        tuple(ITEM + "/options", ContentRule.SCHEMA_VIOLATION));
    }

    /** Escolha fora do schema: as regras próprias não quebram, e só o schema reclama. */
    @Test
    void objectShapedItemsOrOptionsAreOnlySchemaViolations() throws Exception {
        for (String shape : List.of("items", "options")) {
            ObjectNode activity = flags();
            activity.put("variant", "guesswho");
            if ("items".equals(shape)) {
                activity.putObject("items").put("itemKey", "s2-flags-brazil");
            } else {
                ((ObjectNode) activity.get("items").get(0))
                        .putObject("options")
                        .put("optionKey", "brazil");
            }
            ((ObjectNode) this.bundle.get("media")).remove(List.of("flag-brazil", "flag-japan"));
            // Com options fora do formato, o correctOptionKey também não acha a opção (regra da
            // 1.5, anterior à 3.1); nenhuma regra da variante ou da mídia aparece.
            List<ContentRule> expected =
                    "items".equals(shape)
                            ? List.of(ContentRule.SCHEMA_VIOLATION)
                            : List.of(
                                    ContentRule.SCHEMA_VIOLATION,
                                    ContentRule.MISSING_ACCEPTED_ANSWER);
            assertThat(errors())
                    .as(shape)
                    .extracting(ContentError::rule)
                    .contains(ContentRule.SCHEMA_VIOLATION)
                    .containsOnlyElementsOf(expected);
        }
    }
}
