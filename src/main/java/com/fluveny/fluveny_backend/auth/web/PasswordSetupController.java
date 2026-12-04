package com.fluveny.fluveny_backend.auth.web;

import com.fluveny.fluveny_backend.account.AccountSetup;
import com.fluveny.fluveny_backend.platform.security.PublicRoute;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Definição de senha da conta convidada da equipe (história 4.1, FR-32, AD-13): o link do e-mail do
 * primeiro Administrador (e, na 4.3, do convite). Pública e sem {@code X-Fluveny-Client}, como a
 * redefinição da 2.8; com o cookie de uma sessão válida, o {@code SessionAuthenticationFilter}
 * continua exigindo o cabeçalho.
 */
@RestController
@Tag(name = "auth")
@PublicRoute
@RequestMapping("/api/v1/auth")
class PasswordSetupController {

    private final AccountSetup setup;

    PasswordSetupController(AccountSetup setup) {
        this.setup = setup;
    }

    @Operation(
            operationId = "setUpPassword",
            description =
                    "Define a senha da conta convidada da equipe com o token do link (vale 7 dias,"
                            + " uso único) e ativa a conta; o link prova o e-mail. Responde 204"
                            + " sem corpo e não abre sessão. Senha fora da regra: 400"
                            + " VALIDATION_FAILED, sem gastar o token. Token desconhecido,"
                            + " vencido, já usado, de outro link (como o de redefinição) ou de"
                            + " conta que não está mais convidada: 410"
                            + " ACCOUNT_SETUP_LINK_INVALID.")
    @PostMapping("/password-setup")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setUpPassword(@Valid @RequestBody PasswordSetupRequest body) {
        this.setup.complete(body.token(), body.password());
    }
}
