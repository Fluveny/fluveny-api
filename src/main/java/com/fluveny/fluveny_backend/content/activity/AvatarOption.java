package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Opção de uma feature do Avatar (história 3.2): a palavra do chip e o valor gravado na Variável
 * {@code {avatar.<field>}}, em inglês e minúsculas, palavras separadas por um espaço. Não tem
 * segredo.
 */
@Schema(name = "AvatarOption")
public record AvatarOption(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = AvatarOption.VALUE_PATTERN,
                        maxLength = AvatarOption.MAX_VALUE_LENGTH)
                String value) {

    /** O formato do valor: vocabulário em inglês, em minúsculas, separado por um espaço. */
    public static final String VALUE_PATTERN = "^[a-z]+( [a-z]+)*$";

    /** O tamanho máximo do valor. */
    public static final int MAX_VALUE_LENGTH = 30;

    public AvatarOption {
        Objects.requireNonNull(value, "value");
    }
}
