package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Frase personalizada da Fala (história 3.6): montada com as escolhas do Avatar e do Swipe ({@code
 * {avatar.<campo>}}, {@code {likes.<item>}}). Vale para o aluno quando todo placeholder de escolha
 * da variante do pronome dele tem valor e, com {@code whenLikes}, quando {@code
 * {likes.<whenLikes>}} é {@code like}. Não tem segredo: a escolhida é exibida.
 */
@Schema(name = "SpeechPersonalized")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SpeechPersonalized(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "A frase montada com as escolhas.")
                ContentText target,
        @Schema(
                        description =
                                "Só se aplica quando o aluno marcou I LIKE neste item do Swipe.",
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH)
                String whenLikes) {

    public SpeechPersonalized {
        Objects.requireNonNull(target, "target");
    }
}
