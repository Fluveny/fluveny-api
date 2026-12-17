package com.fluveny.fluveny_backend.platform.security;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * O usuário da sessão da requisição (AD-12, história 2.1). O {@code userId} de uma rota vem só
 * daqui, nunca do corpo, da URL ou de um cabeçalho.
 *
 * @param userId o id do usuário
 * @param role o papel do usuário
 * @param metricsId o identificador de {@code events} da conta, para os eventos que a rota publica
 *     (história 3.10); nulo na equipe
 * @param contentApprover se a conta da equipe é Aprovadora de conteúdo (história 8.9, AD-12): lido
 *     da conta a cada requisição, então a mudança do Administrador vale na próxima, sem novo login.
 *     {@code content} confere aqui, sem chamar {@code account}
 * @param name o nome da conta, lido a cada requisição (o autor de uma versão, história 8.9); nulo
 *     se não tem; nunca vai para o log
 */
public record SessionPrincipal(
        String userId, Role role, UUID metricsId, boolean contentApprover, String name) {

    public SessionPrincipal {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(role, "role");
    }

    /** Um usuário sem a marca de Aprovador nem o nome. */
    public SessionPrincipal(String userId, Role role, UUID metricsId) {
        this(userId, role, metricsId, false, null);
    }

    /** Um usuário sem {@code metricsId} (a equipe). */
    public SessionPrincipal(String userId, Role role) {
        this(userId, role, null);
    }

    /**
     * O usuário da sessão da requisição atual.
     *
     * @throws AuthenticationCredentialsNotFoundException sem sessão (vira {@code 401
     *     UNAUTHENTICATED}); não acontece numa rota com {@code @RequiresRole} de papel de usuário
     */
    public static SessionPrincipal current() {
        return find().orElseThrow(() ->
                new AuthenticationCredentialsNotFoundException("Sem sessão de usuário."));
    }

    /**
     * O usuário da sessão da requisição atual, se houver: para rota {@code @PublicRoute} que muda
     * com a sessão (o {@code getStage}, história 2.4). Vazio sem sessão, com sessão vencida ou de
     * conta fora de {@code ACTIVE} e com o token de deploy.
     */
    public static Optional<SessionPrincipal> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SessionPrincipal p) {
            return Optional.of(p);
        }
        return Optional.empty();
    }

    /** Nunca o id inteiro no log. */
    @Override
    public String toString() {
        return "SessionPrincipal[role=" + this.role + "]";
    }
}
