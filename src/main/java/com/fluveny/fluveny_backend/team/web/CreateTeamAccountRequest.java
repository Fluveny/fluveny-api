package com.fluveny.fluveny_backend.team.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fluveny.fluveny_backend.account.StaffRole;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A conta nova da equipe (história 4.3). Corpo fechado: campo desconhecido dá {@code 400}.
 *
 * @param name obrigatório, até 60 caracteres sem os espaços das pontas, que saem (o limite é
 *     conferido em {@code account}, depois de aparar)
 * @param email a API grava em minúsculas
 * @param role {@code ADMIN} ou {@code CONTENT_CREATOR}
 */
@Schema(
        name = "CreateTeamAccountRequest",
        additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
record CreateTeamAccountRequest(
        @Schema(requiredMode = RequiredMode.REQUIRED, minLength = 1, maxLength = 60) @NotBlank
                String name,
        @Schema(requiredMode = RequiredMode.REQUIRED, maxLength = 254, format = "email")
                @NotBlank
                @Email
                @Size(max = 254)
                String email,
        @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull StaffRole role) {

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Sem nome nem e-mail. */
    @Override
    public String toString() {
        return "CreateTeamAccountRequest[role=" + this.role + "]";
    }
}
