package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/** Item do Diagrama de Venn na visão do aluno: o {@link VennItem} sem os campos secretos. */
@Schema(name = "VennItemStudentView")
public record VennItemStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String itemKey,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH,
                        description = "O itemKey de um cartão do Swipe da Unidade (ex. coffee).")
                String swipeItemKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText label,
        @Schema(requiredMode = RequiredMode.REQUIRED) VennSentences sentences) {

    public VennItemStudentView {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(swipeItemKey, "swipeItemKey");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(sentences, "sentences");
    }
}
