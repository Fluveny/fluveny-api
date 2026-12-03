package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Cartaz da Leitura (história 3.3): o nome, o texto e a arte ({@code mediaKey}, imagem que vem no
 * App, com o {@code alt}), e a atribuição opcional da imagem (licença CC e autor, NFR23). Não tem
 * segredo.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ReadingPoster")
public record ReadingPoster(
        @Schema(requiredMode = RequiredMode.REQUIRED) String posterKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText name,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText text,
        @Schema(requiredMode = RequiredMode.REQUIRED) String mediaKey,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "Texto alternativo da imagem, em inglês (UX-DR140).")
                ContentText alt,
        @Schema(
                        description =
                                "A atribuição da imagem (autor e licença CC), em texto simples,"
                                        + " exibida sob ela.",
                        minLength = 1)
                String attribution) {

    public ReadingPoster {
        Objects.requireNonNull(posterKey, "posterKey");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(mediaKey, "mediaKey");
        Objects.requireNonNull(alt, "alt");
    }
}
