package com.fluveny.fluveny_backend.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.SwipeFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gosto que não existe (história 3.8, {@code UNKNOWN_SWIPE_ITEM}): todo {@code whenLikes} e todo
 * {@code {likes.<item>}} aponta para o {@code itemKey} de um Swipe da mesma Unidade. Parte da
 * fixture {@code valid}, com um Swipe de {@code coffee} e {@code tea} no fim do Estágio 1.
 */
class SwipeItemReferenceRulesTest {

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentValidatorTest.SCHEMA_DIR);

    private static final String S1 = "units/unit-1/stages/s1-meet-alex.json";

    private static final String S2 = "units/unit-1/stages/s2-where-from.json";

    private ObjectNode bundle;

    private ObjectNode activity(int stage, int index) {
        return (ObjectNode) this.bundle.get("stages").get(stage).get("activities").get(index);
    }

    private List<ContentError> errors() {
        return VALIDATOR.validateBundle("unit-1", this.bundle);
    }

    /** A Escolha do Estágio 2 com um gosto, a Fala do Estágio 1 com outro e uma Lacuna. */
    private void useLikes(String choiceLike, String speechLike, String gapsPlaceholder)
            throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        SwipeFixtures.addSwipe(this.bundle, "coffee", "tea");
        ((ObjectNode) activity(1, 0).get("items").get(0))
                .putArray("personalized")
                .addObject()
                .put("whenLikes", choiceLike)
                .put("correctOptionKey", "japan");
        activity(0, 4)
                .putArray("personalized")
                .addObject()
                .put("whenLikes", speechLike)
                .put("target", "Coffee, please.");
        ObjectNode gaps = activity(0, 6);
        assertThat(gaps.get("type").asString()).isEqualTo("gaps");
        ObjectNode item = (ObjectNode) gaps.get("items").get(0);
        item.putArray("personalized").addObject().put("accepted", gapsPlaceholder);
    }

    @Test
    void likesOfTheUnitSwipeAreValidEvenInAnotherStage() throws Exception {
        useLikes("coffee", "tea", "{likes.coffee}");
        assertThat(errors()).isEmpty();
    }

    @Test
    void aWhenLikesOrALikesPlaceholderOutsideTheSwipeIsUnknownSwipeItem() throws Exception {
        useLikes("cake", "juice", "{likes.sandwich}");
        assertThat(errors())
                .extracting("file", "pointer", "rule")
                .containsExactly(
                        tuple(
                                S1,
                                "/activities/4/personalized/0/whenLikes",
                                ContentRule.UNKNOWN_SWIPE_ITEM),
                        tuple(
                                S1,
                                "/activities/6/items/0/personalized/0/accepted",
                                ContentRule.UNKNOWN_SWIPE_ITEM),
                        tuple(
                                S2,
                                "/activities/0/items/0/personalized/0/whenLikes",
                                ContentRule.UNKNOWN_SWIPE_ITEM));
    }

    /** Sem Swipe na Unidade, todo gosto é desconhecido; num texto com pronome, na variante. */
    @Test
    void withoutAnySwipeEveryLikeIsUnknownAtTheVariant() throws Exception {
        this.bundle = ContentValidatorBundleTest.bundle("valid");
        ObjectNode target = activity(0, 4).putArray("personalized").addObject().putObject("target");
        target.put("he", "He likes {likes.tea}.");
        target.put("she", "She likes {likes.tea}.");
        target.put("they", "They like it, {avatar.hair}.");
        assertThat(errors())
                .extracting("file", "pointer", "rule")
                .containsExactly(
                        tuple(
                                S1,
                                "/activities/4/personalized/0/target/he",
                                ContentRule.UNKNOWN_SWIPE_ITEM),
                        tuple(
                                S1,
                                "/activities/4/personalized/0/target/she",
                                ContentRule.UNKNOWN_SWIPE_ITEM));
    }
}
