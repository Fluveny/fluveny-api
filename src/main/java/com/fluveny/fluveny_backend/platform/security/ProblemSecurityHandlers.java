package com.fluveny.fluveny_backend.platform.security;

import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import com.fluveny.fluveny_backend.platform.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Escreve os 401 e 403 da segurança no mesmo formato de problema do resto da API (AD-11). Rota sem
 * declaração responde {@code ACCESS_DENIED}: 401 para o anônimo, 403 para o autenticado. Todo 401
 * leva {@code WWW-Authenticate: Bearer realm="fluveny"} (RFC 9110). Um Bearer ou cookie que ninguém
 * reconhece (token de deploy errado, sessão vencida) deixa a requisição anônima e responde 401 como
 * a falta de credencial (história 2.1). A sessão de uma conta desativada também fica anônima, mas o
 * 401 sai com {@code ACCOUNT_DEACTIVATED} (história 4.3), para o Painel dizer por quê.
 */
@Component
class ProblemSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** O 401 da sessão de conta desativada (história 4.3); o mesmo código do 403 do login. */
    static final String ACCOUNT_DEACTIVATED = "ACCOUNT_DEACTIVATED";

    static final String ACCOUNT_DEACTIVATED_DETAIL =
            "Sua conta foi desativada. Fale com a coordenação.";

    private final Problems problems;

    ProblemSecurityHandlers(Problems problems) {
        this.problems = problems;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException)
            throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, Problems.BEARER_CHALLENGE);
        if (!isUndeclared(request)
                && request.getAttribute(SessionAuthenticationFilter.ACCOUNT_DEACTIVATED) != null) {
            this.problems.write(
                    request,
                    response,
                    Problems.of(
                            HttpStatus.UNAUTHORIZED,
                            ACCOUNT_DEACTIVATED,
                            ACCOUNT_DEACTIVATED_DETAIL));
            return;
        }
        ErrorCode code =
                isUndeclared(request) ? ErrorCode.ACCESS_DENIED : ErrorCode.UNAUTHENTICATED;
        this.problems.write(request, response, Problems.of(HttpStatus.UNAUTHORIZED, code));
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException)
            throws IOException {
        this.problems.write(request, response, Problems.of(ErrorCode.ACCESS_DENIED));
    }

    private static boolean isUndeclared(HttpServletRequest request) {
        return request.getAttribute(RouteAuthorizationManager.UNDECLARED_ROUTE) != null;
    }
}
