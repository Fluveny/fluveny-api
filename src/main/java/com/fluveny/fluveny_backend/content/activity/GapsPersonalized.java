package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Resposta personalizada de um item das Lacunas (história 3.7): montada com as escolhas do Avatar e
 * do Swipe ({@code {avatar.<campo>}}, {@code {likes.<item>}}), no molde de {@link
 * SpeechPersonalized}. Vale para o aluno quando todo placeholder de escolha da variante do pronome
 * dele tem valor e, com {@code whenLikes}, quando {@code {likes.<whenLikes>}} é {@code like}. Fica
 * dentro do {@code personalized} do item, que é {@code x-fluveny-secret}.
 */
@Schema(name = "GapsPersonalized")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GapsPersonalized(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "A resposta aceita, montada com as escolhas.")
                ContentText accepted,
        @Schema(
                        description =
                                "Só se aplica quando o aluno marcou I LIKE neste item do Swipe.",
                        pattern = SwipeItem.ITEM_KEY_PATTERN,
                        maxLength = SwipeItem.MAX_ITEM_KEY_LENGTH)
                String whenLikes) {

    public GapsPersonalized {
        Objects.requireNonNull(accepted, "accepted");
    }
}
