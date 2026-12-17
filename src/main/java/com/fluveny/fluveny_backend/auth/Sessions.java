package com.fluveny.fluveny_backend.auth;

import com.fluveny.fluveny_backend.account.ActiveUsers;
import com.fluveny.fluveny_backend.auth.infrastructure.Session;
import com.fluveny.fluveny_backend.auth.infrastructure.SessionStore;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.security.SessionAuthenticator;
import com.fluveny.fluveny_backend.platform.security.SessionAuthenticator.AuthenticatedSession;
import com.fluveny.fluveny_backend.platform.security.SessionAuthenticator.Rejected;
import com.fluveny.fluveny_backend.platform.security.SessionAuthenticator.Result;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Sessões opacas (AD-12, história 2.1): o token são 32 bytes aleatórios em base64url, e {@code
 * sessions} guarda só o sha256 dele ({@link OpaqueTokens}). A sessão do {@code STUDENT} dura 30
 * dias e desliza: quando passou mais de 1 dia desde a última renovação, o vencimento volta a ser
 * agora + 30 dias. A sessão da equipe ({@code ADMIN} e {@code CONTENT_CREATOR}, história 4.2) dura
 * 12 horas absolutas, sem renovação ({@code [ASSUMPTION]}).
 *
 * <p>É a implementação da porta {@link SessionAuthenticator} da {@code platform}: a cada requisição
 * com token, confere a sessão, o vencimento e o {@code status} da conta em {@code account}. A
 * sessão de conta fora de {@code ACTIVE}, ou encerrada pela desativação (história 4.3), é recusada
 * como {@link Rejected#ACCOUNT_DEACTIVATED}. O token nunca vai para o log.
 */
@Service
public class Sessions implements SessionAuthenticator {

    /** A duração da sessão e do cookie do Aluno. */
    public static final Duration STUDENT_TTL = Duration.ofDays(30);

    /** A duração da sessão e do cookie da equipe, sem renovação ({@code [ASSUMPTION]}). */
    public static final Duration STAFF_TTL = Duration.ofHours(12);

    /** De quanto em quanto tempo a sessão desliza. */
    static final Duration RENEW_EVERY = Duration.ofDays(1);

    private final SessionStore store;

    private final ActiveUsers users;

    private final Clock clock;

    Sessions(SessionStore store, ActiveUsers users, Clock clock) {
        this.store = store;
        this.users = users;
        this.clock = clock;
    }

    /**
     * Cria a sessão da conta.
     *
     * @return o token, que só o cliente guarda, e o vencimento
     */
    public NewSession create(String userId, Role role) {
        String token = OpaqueTokens.generate();
        Instant now = now();
        Instant expiresAt = now.plus(ttl(role));
        this.store.insert(new Session(OpaqueTokens.hash(token), userId, role, now, expiresAt));
        return new NewSession(token, expiresAt);
    }

    /** Quanto dura a sessão do papel: 30 dias para o Aluno, 12 horas para a equipe. */
    public static Duration ttl(Role role) {
        return (role == Role.STUDENT) ? STUDENT_TTL : STAFF_TTL;
    }

    /**
     * Encerra a sessão do token (o logout, história 2.3): a partir daqui ela não autentica mais.
     * Sem token, ou com um que ninguém reconhece, não faz nada.
     */
    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        this.store.deleteByTokenHash(OpaqueTokens.hash(token));
    }

    /**
     * Encerra todas as sessões da conta (a redefinição de senha, história 2.8): nenhuma delas
     * autentica mais, em nenhum aparelho.
     */
    public void revokeAll(String userId) {
        this.store.deleteByUser(userId);
    }

    /**
     * Encerra todas as sessões da conta, menos a do token (a troca de senha, história 2.9): o
     * aparelho que trocou segue entrando. Sem token, encerra todas.
     */
    public void revokeAllExcept(String userId, String keptToken) {
        if (keptToken == null || keptToken.isBlank()) {
            revokeAll(userId);
            return;
        }
        this.store.deleteByUserExcept(userId, OpaqueTokens.hash(keptToken));
    }

    /**
     * Encerra todas as sessões vivas da conta desativada (história 4.3): elas nunca mais
     * autenticam, e a próxima requisição com uma delas responde {@code 401 ACCOUNT_DEACTIVATED} até
     * o vencimento de sempre, quando o TTL as apaga.
     */
    public void revokeForDeactivation(String userId) {
        this.store.revokeByUser(userId, now());
    }

    @Override
    public Result authenticate(String token) {
        if (token == null || token.isEmpty()) {
            return Rejected.UNKNOWN;
        }
        String tokenHash = OpaqueTokens.hash(token);
        Optional<Session> found = this.store.findByTokenHash(tokenHash);
        if (found.isEmpty()) {
            return Rejected.UNKNOWN;
        }
        Session session = found.get();
        Instant now = now();
        if (!session.expiresAt().isAfter(now)) {
            return Rejected.UNKNOWN;
        }
        Optional<ActiveUsers.ActiveUser> user =
                (session.revokedAt() == null)
                        ? this.users.find(session.userId())
                        : Optional.empty();
        if (user.isEmpty()) {
            // Só a conta da equipe desativada ouve "desativada", enquanto continua DEACTIVATED
            // (reativada, a sessão antiga é só desconhecida). Aluno ou outro status: desconhecida.
            return this.users.isDeactivatedStaff(session.userId())
                    ? Rejected.ACCOUNT_DEACTIVATED
                    : Rejected.UNKNOWN;
        }
        Instant renewedUntil = null;
        // Só o Aluno desliza; a última renovação foi em expiresAt - 30 dias.
        if (user.get().role() == Role.STUDENT
                && session.expiresAt().minus(STUDENT_TTL).plus(RENEW_EVERY).isBefore(now)) {
            renewedUntil = now.plus(STUDENT_TTL);
            this.store.renew(tokenHash, renewedUntil);
        }
        return new AuthenticatedSession(
                user.get().userId(),
                user.get().role(),
                renewedUntil,
                user.get().metricsId(),
                user.get().contentApprover(),
                user.get().name());
    }

    private Instant now() {
        return this.clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * Uma sessão recém-criada.
     *
     * @param token o token, que nunca vai para o log
     */
    public record NewSession(String token, Instant expiresAt) {

        @Override
        public String toString() {
            return "NewSession[expiresAt=" + this.expiresAt + "]";
        }
    }
}
