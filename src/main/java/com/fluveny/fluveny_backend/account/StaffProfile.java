package com.fluveny.fluveny_backend.account;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * O perfil da conta da equipe (história 4.2, FR-3): o que o Painel mostra na navegação lateral e
 * usa para escolher as áreas. Montado só pelo {@link StaffProfiles}.
 *
 * @param name o nome da conta; nulo se não tem
 * @param email o e-mail da conta, normalizado
 * @param role o papel: {@code ADMIN} ou {@code CONTENT_CREATOR}
 * @param contentApprover se a conta é Aprovadora de conteúdo (história 8.9, AD-12): o Painel mostra
 *     APROVAR só com ela
 */
@Schema(name = "StaffProfile")
public record StaffProfile(
        @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String email,
        @Schema(requiredMode = RequiredMode.REQUIRED) StaffRole role,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean contentApprover) {

    /** Sem nome nem e-mail. */
    @Override
    public String toString() {
        return "StaffProfile[role=" + this.role + "]";
    }
}
