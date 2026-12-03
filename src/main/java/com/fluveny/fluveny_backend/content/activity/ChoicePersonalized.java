package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * A opção certa de um item da Escolha pelo gosto do aluno (história 3.8): vale quando {@code
 * {likes.<whenLikes>}} do aluno é {@code like}. Fica dentro do {@code personalized} do item, que é
 * {@code x-fluveny-secret}.
 */
@Schema(name = "ChoicePersonalized")
public record ChoicePersonalized(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "O itemKey do Swipe; vale quando o aluno marcou I LIKE nele.",
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH)
                String whenLikes,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "A opção certa para quem gosta do item.")
                String correctOptionKey) {

    public ChoicePersonalized {
        Objects.requireNonNull(whenLikes, "whenLikes");
        Objects.requireNonNull(correctOptionKey, "correctOptionKey");
    }
}
