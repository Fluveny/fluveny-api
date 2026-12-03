package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * O cartão ouro do Avatar depois do DONE (história 3.2, "Describe yourself"): título e parágrafo,
 * com {@code {avatar.<field>}} só das features da Atividade. Não tem segredo.
 */
@Schema(name = "AvatarParagraph")
public record AvatarParagraph(
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText text) {

    public AvatarParagraph {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(text, "text");
    }
}
