package com.fluveny.fluveny_backend.learning.student;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fluveny.fluveny_backend.account.StudentLikes;
import com.fluveny.fluveny_backend.content.activity.SwipeItem;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * As escolhas do Aluno num Swipe (história 3.4, FR-21): {@code like} ou {@code dislike} em cada
 * cartão, pelo {@code itemKey}. Corpo fechado: campo desconhecido, valor fora de {@code like} e
 * {@code dislike} ou {@code itemKey} fora do formato do Swipe ({@value SwipeItem#ITEM_KEY_PATTERN},
 * até {@value SwipeItem#MAX_ITEM_KEY_LENGTH} caracteres) dá {@code 400}, sem ecoar a chave.
 *
 * @param versionId a Versão de Unidade exibida
 * @param activityKey o Swipe
 * @param choices a escolha de cada cartão, {@code itemKey → like | dislike}
 */
@Schema(name = "SwipeChoices", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record SwipeChoices(
        @Schema(requiredMode = RequiredMode.REQUIRED, pattern = "^sha256:[0-9a-f]{64}$")
                @NotNull
                @Pattern(regexp = "^sha256:[0-9a-f]{64}$")
                String versionId,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = "^[a-z0-9]+(-[a-z0-9]+)*$",
                        maxLength = 200)
                @NotNull
                @Size(max = 200)
                @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$")
                String activityKey,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "A escolha de cada cartão: itemKey → like ou dislike. Exatamente"
                                        + " os itemKey do Swipe daquela versão; itemKey no"
                                        + " formato ^[a-z][a-zA-Z0-9]*$, até 40 caracteres.")
                @NotNull
                @Size(max = 10)
                Map<String, StudentLikes.Preference> choices) {

    private static final java.util.regex.Pattern ITEM_KEY =
            java.util.regex.Pattern.compile(SwipeItem.ITEM_KEY_PATTERN);

    /**
     * {@code itemKey} fora do formato: a leitura falha, e a rota responde {@code 400
     * VALIDATION_FAILED} sem ecoar a chave.
     */
    public SwipeChoices {
        if (choices != null) {
            for (String itemKey : choices.keySet()) {
                if (itemKey.length() > SwipeItem.MAX_ITEM_KEY_LENGTH
                        || !ITEM_KEY.matcher(itemKey).matches()) {
                    throw new IllegalArgumentException("itemKey fora do formato.");
                }
            }
        }
    }

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Sem as escolhas. */
    @Override
    public String toString() {
        return "SwipeChoices[versionId="
                + this.versionId
                + ", activityKey="
                + this.activityKey
                + "]";
    }
}
