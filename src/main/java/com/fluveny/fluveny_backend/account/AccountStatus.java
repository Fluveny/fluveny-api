package com.fluveny.fluveny_backend.account;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * O estado da conta (AD-13). Só {@link #ACTIVE} autentica. A equipe nasce {@link #INVITED} (4.1) e
 * o Administrador a desativa e reativa (4.3).
 */
@Schema(name = "AccountStatus")
public enum AccountStatus {
    INVITED,
    ACTIVE,
    DEACTIVATED
}
