package com.fluveny.fluveny_backend.account;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * Uma conta da equipe na lista do Administrador (história 4.3, FR-32, UX-DR156). Montada só pelo
 * {@link StaffAccounts}; nunca traz o hash da senha nem conta de Aluno.
 *
 * @param id o id da conta
 * @param name o nome da conta; nulo se não tem (o primeiro Administrador da 4.1 pode não ter)
 * @param email o e-mail da conta, normalizado
 * @param role o papel: {@code ADMIN} ou {@code CONTENT_CREATOR}
 * @param status {@code INVITED} (convite enviado), {@code ACTIVE} ou {@code DEACTIVATED}
 * @param contentApprover se a conta é Aprovadora de conteúdo (história 8.9, AD-12)
 */
@Schema(name = "TeamAccount")
public record TeamAccount(
        @Schema(requiredMode = RequiredMode.REQUIRED) String id,
        @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String email,
        @Schema(requiredMode = RequiredMode.REQUIRED) StaffRole role,
        @Schema(requiredMode = RequiredMode.REQUIRED) AccountStatus status,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean contentApprover) {

    /** Sem nome nem e-mail. */
    @Override
    public String toString() {
        return "TeamAccount[role="
                + this.role
                + ", status="
                + this.status
                + ", contentApprover="
                + this.contentApprover
                + "]";
    }
}
