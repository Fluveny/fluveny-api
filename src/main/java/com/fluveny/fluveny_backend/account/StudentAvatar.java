package com.fluveny.fluveny_backend.account;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.regex.Pattern;

/**
 * As escolhas do Avatar do Aluno (história 3.2, FR-21, AD-8): as Variáveis {@code
 * {avatar.skinTone}}, {@code {avatar.height}}, {@code {avatar.hair}} e {@code {avatar.eyes}}.
 * Formato estável, lido pelas histórias 3.6 e 3.7: cada valor é o {@code value} da opção escolhida,
 * vocabulário em inglês, em minúsculas, palavras separadas por um espaço, até {@value #MAX_LENGTH}
 * caracteres; nulo sem escolha. Em {@code users}, o subdocumento {@code avatar}. Gravado só por
 * {@link StudentProfiles#updateProfile}, campo a campo.
 *
 * @param skinTone o tom de pele
 * @param height a altura
 * @param hair o cabelo
 * @param eyes os olhos
 */
@Schema(
        name = "StudentAvatar",
        description =
                "As escolhas do Avatar (Variáveis {avatar.<campo>}): o value da opção escolhida,"
                        + " em inglês e minúsculas. Campo ausente ou nulo: sem escolha.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StudentAvatar(
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        pattern = VALUE_PATTERN,
                        maxLength = MAX_LENGTH)
                String skinTone,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        pattern = VALUE_PATTERN,
                        maxLength = MAX_LENGTH)
                String height,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        pattern = VALUE_PATTERN,
                        maxLength = MAX_LENGTH)
                String hair,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        pattern = VALUE_PATTERN,
                        maxLength = MAX_LENGTH)
                String eyes) {

    /** O formato de um valor, o mesmo do {@code value} da opção no schema do Avatar. */
    public static final String VALUE_PATTERN = "^[a-z]+( [a-z]+)*$";

    /** O tamanho máximo de um valor. */
    public static final int MAX_LENGTH = 30;

    private static final Pattern VALUE = Pattern.compile(VALUE_PATTERN);

    /** Se nenhum campo tem valor. Fora do JSON e do contrato. */
    @JsonIgnore
    public boolean isEmpty() {
        return this.skinTone == null
                && this.height == null
                && this.hair == null
                && this.eyes == null;
    }

    /** Os campos de {@code change} que têm valor por cima destes (merge por campo). */
    public StudentAvatar merge(StudentAvatar change) {
        if (change == null) {
            return this;
        }
        return new StudentAvatar(
                (change.skinTone != null) ? change.skinTone : this.skinTone,
                (change.height != null) ? change.height : this.height,
                (change.hair != null) ? change.hair : this.hair,
                (change.eyes != null) ? change.eyes : this.eyes);
    }

    /** Se o valor segue o formato: nulo vale (sem escolha). */
    static boolean validValue(String value) {
        return value == null || (value.length() <= MAX_LENGTH && VALUE.matcher(value).matches());
    }

    /** Sem os valores (dado pessoal). */
    @Override
    public String toString() {
        return "StudentAvatar[***]";
    }
}
