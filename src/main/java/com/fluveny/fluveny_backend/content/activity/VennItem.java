package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Item do Diagrama de Venn (história 3.11). O {@code itemKey} é chave da Unidade (o Item do
 * resultado); o {@code swipeItemKey} é o {@code itemKey} de um cartão do Swipe, a Variável {@code
 * {likes.<item>}} que diz se o aluno gosta. {@code alexLikes} e {@code justification} são {@code
 * x-fluveny-secret}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "VennItem")
public record VennItem(
        @Schema(requiredMode = RequiredMode.REQUIRED) String itemKey,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH,
                        description = "O itemKey de um cartão do Swipe da Unidade (ex. coffee).")
                String swipeItemKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText label,
        @Schema(requiredMode = RequiredMode.REQUIRED, description = "Se Alex gosta do item.")
                Boolean alexLikes,
        @Schema(requiredMode = RequiredMode.REQUIRED) VennSentences sentences,
        ContentText justification) {

    public VennItem {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(swipeItemKey, "swipeItemKey");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(alexLikes, "alexLikes");
        Objects.requireNonNull(sentences, "sentences");
    }
}
