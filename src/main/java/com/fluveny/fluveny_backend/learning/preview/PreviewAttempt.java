package com.fluveny.fluveny_backend.learning.preview;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fluveny.fluveny_backend.content.activity.Answer;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Uma resposta na prévia da equipe (história 4.4, AD-7, AD-8): a Atividade, a resposta e as
 * Variáveis de exemplo com que ela é corrigida. Sem {@code attemptId}, tempo de estudo nem {@code
 * deviceId}: nada é gravado. Corpo fechado: campo desconhecido dá {@code 400}.
 *
 * @param vars valores por placeholder, sem as chaves ({@code name}, {@code country}, {@code
 *     avatar.hair}, {@code likes.coffee}); ausente vale vazio
 * @param pronounSet o Conjunto de pronomes; ausente vale {@code THEY}
 */
@Schema(name = "PreviewAttempt", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record PreviewAttempt(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = PreviewAttempt.KEY_PATTERN,
                        maxLength = PreviewAttempt.KEY_MAX)
                @NotNull
                @Size(max = PreviewAttempt.KEY_MAX)
                @Pattern(regexp = PreviewAttempt.KEY_PATTERN)
                String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Valid Answer answer,
        @Schema(
                        description = PreviewAttempt.VARS_DESCRIPTION,
                        maxProperties = PreviewAttempt.MAX_VARS)
                @Size(max = PreviewAttempt.MAX_VARS)
                Map<
                                @NotNull @Size(max = PreviewAttempt.VAR_KEY_MAX)
                                @Pattern(regexp = PreviewAttempt.VAR_KEY_PATTERN) String,
                                @NotNull @Size(max = PreviewAttempt.VAR_VALUE_MAX) String>
                        vars,
        @Schema(description = "O Conjunto de pronomes de exemplo; ausente vale THEY.")
                PronounSet pronounSet) {

    /** Limite de entradas em {@code vars}. */
    public static final int MAX_VARS = 50;

    /** O formato do {@code activityKey} (kebab-case). */
    public static final String KEY_PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$";

    /** O tamanho máximo do {@code activityKey}. */
    public static final int KEY_MAX = 200;

    /** O formato de uma chave de {@code vars}. */
    public static final String VAR_KEY_PATTERN = "^[A-Za-z][A-Za-z0-9.]*$";

    /** O tamanho máximo de uma chave de {@code vars}. */
    public static final int VAR_KEY_MAX = 64;

    /** O tamanho máximo de um valor de {@code vars}. */
    public static final int VAR_VALUE_MAX = 100;

    /** A descrição de {@code vars} no contrato. */
    public static final String VARS_DESCRIPTION =
            "As Variáveis de exemplo, por placeholder sem as chaves (name, country,"
                    + " avatar.<campo>, likes.<item>). Até "
                    + MAX_VARS
                    + " entradas; chave de até "
                    + VAR_KEY_MAX
                    + " caracteres, valor de até "
                    + VAR_VALUE_MAX
                    + ".";

    public PreviewAttempt {
        vars = (vars == null) ? Map.of() : vars;
    }

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Sem as Variáveis (nomes de exemplo). */
    @Override
    public String toString() {
        return "PreviewAttempt[activityKey="
                + this.activityKey
                + ", pronounSet="
                + this.pronounSet
                + ", vars=***]";
    }
}
