package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Um cartão do Swipe (história 3.4): a Variável que a escolha grava ({@code {likes.<itemKey>}}), o
 * nome do item e as frases do menu para I LIKE e I DON'T LIKE. Não tem segredo.
 */
@Schema(name = "SwipeItem")
public record SwipeItem(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH)
                String itemKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText label,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText likeSentence,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText dislikeSentence) {

    /** O formato do {@code itemKey}: o da gramática {@code likes.<item>} do {@code text.schema}. */
    public static final String ITEM_KEY_PATTERN = "^[a-z][a-zA-Z0-9]*$";

    /** O tamanho máximo do {@code itemKey}. */
    public static final int MAX_ITEM_KEY_LENGTH = 40;

    public SwipeItem {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(likeSentence, "likeSentence");
        Objects.requireNonNull(dislikeSentence, "dislikeSentence");
    }
}
