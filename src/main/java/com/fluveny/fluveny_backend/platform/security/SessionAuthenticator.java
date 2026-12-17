package com.fluveny.fluveny_backend.platform.security;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Porta da sessão do usuário (AD-12, história 2.1): a {@code platform} lê o token do cookie {@link
 * SessionCookie#NAME} ou do {@code Authorization: Bearer} e pergunta aqui de quem é. O módulo
 * {@code auth} implementa, conferindo a sessão em {@code sessions} e o {@code status} da conta em
 * {@code account}. Sem implementação, nenhuma sessão é aceita.
 */
public interface SessionAuthenticator {

    /**
     * A sessão do token, se ela existe, não venceu e a conta está ativa. Uma sessão deslizante pode
     * ser renovada aqui ({@link AuthenticatedSession#renewedUntil()}).
     *
     * @param token o token como o cliente enviou (nunca vai para o log)
     * @return a sessão; {@link Rejected#UNKNOWN} se o token não é de ninguém ou venceu; {@link
     *     Rejected#ACCOUNT_DEACTIVATED} se a sessão é de uma conta da equipe desativada (história
     *     4.3); Aluno ou conta em outro status fora de {@code ACTIVE}: {@link Rejected#UNKNOWN}
     */
    Result authenticate(String token);

    /** O que a porta responde: a sessão ou o motivo da recusa. */
    sealed interface Result permits AuthenticatedSession, Rejected {}

    /** Por que o token não autentica. */
    enum Rejected implements Result {
        /** Ninguém reconhece o token, ou a sessão venceu: a requisição segue anônima. */
        UNKNOWN,
        /**
         * A sessão é de uma conta fora de {@code ACTIVE} (desativada pelo Administrador, história
         * 4.3): a requisição segue anônima, e o 401 de uma rota com papel sai com {@code code}
         * {@code ACCOUNT_DEACTIVATED}.
         */
        ACCOUNT_DEACTIVATED
    }

    /**
     * Uma sessão reconhecida.
     *
     * @param userId o id do usuário, a única fonte do {@code userId} nas rotas
     * @param role o papel do usuário
     * @param renewedUntil o novo vencimento, se a sessão foi renovada agora; senão {@code null}
     * @param metricsId o identificador de {@code events} da conta (história 3.10); nulo na equipe
     * @param contentApprover se a conta da equipe é Aprovadora de conteúdo (história 8.9, AD-12),
     *     lido da conta a cada requisição
     * @param name o nome da conta, lido a cada requisição; nulo se não tem (nunca vai para o log)
     */
    record AuthenticatedSession(
            String userId,
            Role role,
            Instant renewedUntil,
            UUID metricsId,
            boolean contentApprover,
            String name)
            implements Result {

        public AuthenticatedSession {
            Objects.requireNonNull(userId, "userId");
            Objects.requireNonNull(role, "role");
        }

        /** Uma sessão sem a marca de Aprovador nem o nome. */
        public AuthenticatedSession(
                String userId, Role role, Instant renewedUntil, UUID metricsId) {
            this(userId, role, renewedUntil, metricsId, false, null);
        }

        /** Uma sessão sem {@code metricsId} (a equipe). */
        public AuthenticatedSession(String userId, Role role, Instant renewedUntil) {
            this(userId, role, renewedUntil, null);
        }

        /** Sem id nem nome. */
        @Override
        public String toString() {
            return "AuthenticatedSession[role=" + this.role + "]";
        }
    }
}
