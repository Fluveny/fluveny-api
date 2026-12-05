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
                        pattern = "^[a-z0-9]+(-[a-z0-9]+)*$",
                        maxLength = 200)
                @NotNull
                @Size(max = 200)
                @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$")
                String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Valid Answer answer,
        @Schema(
                        description =
                                "As Variáveis de exemplo, por placeholder sem as chaves (name,"
                                        + " country, avatar.<campo>, likes.<item>). Até "
                                        + PreviewAttempt.MAX_VARS
                                        + " entradas; chave de até 64 caracteres, valor de até 100.",
                        maxProperties = PreviewAttempt.MAX_VARS)
                @Size(max = PreviewAttempt.MAX_VARS)
                Map<
                                @NotNull @Size(max = 64)
                                @Pattern(regexp = "^[A-Za-z][A-Za-z0-9.]*$") String,
                                @NotNull @Size(max = 100) String>
                        vars,
        @Schema(description = "O Conjunto de pronomes de exemplo; ausente vale THEY.")
                PronounSet pronounSet) {

    /** Limite de entradas em {@code vars}. */
    public static final int MAX_VARS = 50;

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
