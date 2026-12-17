package com.fluveny.fluveny_backend.team.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;

/**
 * A marca de Aprovador de conteúdo (história 8.9, AD-12). Corpo fechado: campo desconhecido dá
 * {@code 400}.
 *
 * @param contentApprover {@code true} marca, {@code false} desmarca
 */
@Schema(
        name = "ContentApproverRequest",
        additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
record ContentApproverRequest(
        @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Boolean contentApprover) {

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }
}
