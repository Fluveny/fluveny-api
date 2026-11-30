package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Opção da Escolha: tem {@code text}, {@code mediaKey} ou os dois. Com {@code mediaKey}, o {@code
 * alt} é o texto alternativo da imagem (história 3.1, UX-DR140). Não tem segredo.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ChoiceOption")
public record ChoiceOption(
        @Schema(requiredMode = RequiredMode.REQUIRED) String optionKey,
        ContentText text,
        String mediaKey,
        ContentText alt) {

    public ChoiceOption {
        Objects.requireNonNull(optionKey, "optionKey");
    }
}
