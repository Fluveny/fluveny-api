package com.fluveny.fluveny_backend.content;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Um Swipe para os pacotes de teste que usam gostos ({@code whenLikes}, {@code {likes.<item>}}):
 * desde a história 3.8, todo gosto aponta para o {@code itemKey} de um Swipe da mesma Unidade
 * ({@code UNKNOWN_SWIPE_ITEM}).
 */
public final class SwipeFixtures {

    /** Os gostos que os testes usam. */
    public static final String[] ITEMS = {"coffee", "tea", "cake", "juice", "sandwich"};

    private SwipeFixtures() {}

    /** Acrescenta no fim do primeiro Estágio o Swipe {@code s1-test-swipe} com {@link #ITEMS}. */
    public static ObjectNode addSwipe(ObjectNode bundle) {
        return addSwipe(bundle, ITEMS);
    }

    /** Acrescenta no fim do primeiro Estágio o Swipe {@code s1-test-swipe} com {@code itemKeys}. */
    public static ObjectNode addSwipe(ObjectNode bundle, String... itemKeys) {
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(0).get("activities");
        ObjectNode swipe =
                activities
                        .addObject()
                        .put("activityKey", "s1-test-swipe")
                        .put("type", "swipe")
                        .put("title", "What do you like?")
                        .put("instruction", "Do you like it?");
        ArrayNode items = swipe.putArray("items");
        for (String itemKey : itemKeys) {
            items.addObject()
                    .put("itemKey", itemKey)
                    .put("label", itemKey)
                    .put("likeSentence", "I like " + itemKey + ".")
                    .put("dislikeSentence", "I don't like " + itemKey + ".");
        }
        swipe.put("menuTitle", "Your menu");
        return swipe;
    }
}
