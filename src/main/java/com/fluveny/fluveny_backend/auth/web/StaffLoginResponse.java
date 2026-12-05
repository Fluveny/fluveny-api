package com.fluveny.fluveny_backend.auth.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.account.StaffProfile;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * A conta da equipe e, só no Android, o token da sessão: a resposta do login do Painel (história
 * 4.2). No web o token vai só no cookie.
 *
 * @param sessionToken só com {@code X-Fluveny-Client: android}, como no login do Aluno
 */
@Schema(name = "StaffLoginResponse")
record StaffLoginResponse(
        @Schema(requiredMode = RequiredMode.REQUIRED) StaffProfile staff,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        description =
                                "Só no Android (X-Fluveny-Client: android). No web, o token vai"
                                        + " só no cookie fluveny_session.")
                @JsonInclude(JsonInclude.Include.NON_NULL)
                String sessionToken) {

    /** Nunca o token. */
    @Override
    public String toString() {
        return "StaffLoginResponse[***]";
    }
}
