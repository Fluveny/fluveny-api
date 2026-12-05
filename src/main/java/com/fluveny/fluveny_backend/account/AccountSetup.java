package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.OneTimeToken;
import com.fluveny.fluveny_backend.account.infrastructure.OneTimeTokenStore;
import com.fluveny.fluveny_backend.account.infrastructure.TokenPurpose;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.mail.MailPriority;
import com.fluveny.fluveny_backend.mail.MailSender;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Conta convidada da equipe e definição de senha (história 4.1, FR-32, AD-13, AD-15): cria a conta
 * {@code INVITED}, sem senha, emite o token {@code ACCOUNT_SETUP} de uso único em {@code
 * one_time_tokens} (só o hash, 7 dias) e põe o e-mail com o link no outbox com prioridade {@code
 * HIGH}; consome o token e ativa a conta. {@code team} chama o convite e a reemissão (o primeiro
 * Administrador; o convite da 4.3), e {@code auth}, a definição (AD-3).
 *
 * <p>O token, o link, a senha e o e-mail nunca vão para o log, o Sentry nem a resposta: saem só no
 * texto do e-mail.
 */
@Service
public class AccountSetup {

    /** Quanto vale o link. */
    static final Duration VALIDITY = Duration.ofDays(7);

    static final String SUBJECT = "Set your Fluveny password";

    static final String PATH = "/definir-senha?token=";

    static final String LINK_INVALID = "ACCOUNT_SETUP_LINK_INVALID";

    private final UserStore users;

    private final OneTimeTokenStore tokens;

    private final Passwords passwords;

    private final MailSender mail;

    private final Clock clock;

    private final String appUrl;

    AccountSetup(
            UserStore users,
            OneTimeTokenStore tokens,
            Passwords passwords,
            MailSender mail,
            Clock clock,
            @Value("${fluveny.app.url:}") String appUrl) {
        this.users = users;
        this.tokens = tokens;
        this.passwords = passwords;
        this.mail = mail;
        this.clock = clock;
        this.appUrl = EmailConfirmation.stripTrailingSlashes(appUrl.strip());
    }

    /** As contas do papel, em qualquer status, sem dado pessoal. */
    public List<StaffAccount> accountsWithRole(Role role) {
        return this.users.findByRole(role).stream()
                .map(user -> new StaffAccount(user.id(), user.status()))
                .toList();
    }

    /**
     * Se a conta é do e-mail (normalizado como no cadastro), sem devolver o e-mail dela.
     *
     * @return {@code false} se a conta não existe ou tem outro e-mail
     */
    public boolean hasEmail(String userId, String email) {
        String normalized = RegisterStudent.normalizeEmail(email);
        return this.users
                .findById(userId)
                .map(user -> normalized.equals(user.email()))
                .orElse(false);
    }

    /**
     * Cria a conta {@code INVITED} da equipe e enfileira o link de definição de senha. A conta
     * nasce sem senha, sem data de nascimento, sem consentimento de Aluno e sem e-mail confirmado
     * (o link confirma).
     *
     * @param email como veio; normalizado como no cadastro
     * @param role o papel da equipe ({@code ADMIN} ou {@code CONTENT_CREATOR})
     * @param name opcional
     * @return {@link InviteOutcome#EMAIL_TAKEN} se o e-mail já tem conta: nada é gravado nem
     *     enviado
     */
    public InviteOutcome invite(String email, Role role, String name) {
        if (role != Role.ADMIN && role != Role.CONTENT_CREATOR) {
            throw new IllegalArgumentException("Convite só para a equipe.");
        }
        String normalized = RegisterStudent.normalizeEmail(email);
        Instant now = now();
        User user =
                new User(
                        null,
                        normalized,
                        null,
                        null,
                        role,
                        AccountStatus.INVITED,
                        UUID.randomUUID(),
                        name,
                        null,
                        null,
                        null,
                        null,
                        now,
                        null,
                        null,
                        null);
        Optional<String> id = this.users.insert(user);
        if (id.isEmpty()) {
            return InviteOutcome.EMAIL_TAKEN;
        }
        issue(id.get(), normalized, name);
        return InviteOutcome.INVITED;
    }

    /**
     * Emite um link novo para a conta, só se ela ainda está {@code INVITED} e não tem link {@code
     * ACCOUNT_SETUP} no prazo. O link novo apaga os anteriores (já vencidos).
     *
     * @return {@code true} se um link novo foi enfileirado
     */
    public boolean renewExpiredLink(String userId) {
        Optional<User> found = this.users.findById(userId);
        if (found.isEmpty() || found.get().status() != AccountStatus.INVITED) {
            return false;
        }
        User user = found.get();
        if (this.tokens.existsValid(user.id(), TokenPurpose.ACCOUNT_SETUP, now())) {
            return false;
        }
        issue(user.id(), user.email(), user.name());
        return true;
    }

    /**
     * Emite um link novo para a conta {@code INVITED}, apagando os anteriores (a reativação de um
     * convite, história 4.3). Não confere o prazo dos anteriores: a desativação já os apagou.
     *
     * @return {@code false} se a conta não existe ou não está {@code INVITED}: nada é enviado
     */
    boolean reissue(String userId) {
        Optional<User> found = this.users.findById(userId);
        if (found.isEmpty() || found.get().status() != AccountStatus.INVITED) {
            return false;
        }
        User user = found.get();
        issue(user.id(), user.email(), user.name());
        return true;
    }

    /**
     * Apaga todos os links de uso único da conta, de qualquer propósito: definição e redefinição de
     * senha, confirmação e troca de e-mail (a desativação, história 4.3).
     */
    void revokeLinks(String userId) {
        this.tokens.deleteAllFor(userId);
    }

    /**
     * Consome o token e ativa a conta convidada com a senha: grava o hash, {@code ACTIVE} e o
     * {@code emailVerifiedAt}. O uso apaga os outros links de definição da conta. Não abre sessão.
     *
     * @param password na regra única (conferida antes de gastar o token)
     * @throws ApiException {@code 400 VALIDATION_FAILED} se a senha está fora da regra (o token
     *     fica intacto); {@code 410 ACCOUNT_SETUP_LINK_INVALID} se o token é desconhecido, venceu,
     *     já foi usado ou é de outro propósito, ou se a conta não está mais {@code INVITED} com o
     *     e-mail do token (o token é gasto mesmo assim)
     */
    public void complete(String token, String password) {
        if (PasswordPolicy.violation(password).isPresent()) {
            throw RegisterStudent.invalid("password", PasswordPolicy.MESSAGE);
        }
        Instant now = now();
        Optional<OneTimeToken> consumed =
                (token == null || token.isBlank())
                        ? Optional.empty()
                        : this.tokens.consume(
                                OpaqueTokens.hash(token), TokenPurpose.ACCOUNT_SETUP, now);
        OneTimeToken found = consumed.orElseThrow(AccountSetup::linkInvalid);
        this.tokens.deleteByUser(found.userId(), TokenPurpose.ACCOUNT_SETUP);
        String hash = this.passwords.hash(password);
        if (!this.users.activateInvited(found.userId(), found.email(), hash, now)) {
            throw linkInvalid();
        }
    }

    /** Apaga os links anteriores, grava o token novo e enfileira o e-mail. */
    private void issue(String userId, String email, String name) {
        Instant now = now();
        String token = OpaqueTokens.generate();
        this.tokens.deleteByUser(userId, TokenPurpose.ACCOUNT_SETUP);
        this.tokens.insert(
                new OneTimeToken(
                        OpaqueTokens.hash(token),
                        userId,
                        TokenPurpose.ACCOUNT_SETUP,
                        email,
                        now,
                        now.plus(VALIDITY)));
        this.mail.enqueue(email, SUBJECT, text(name, token), MailPriority.HIGH);
    }

    private static ApiException linkInvalid() {
        return new ApiException(
                HttpStatus.GONE,
                LINK_INVALID,
                "Este link de definição de senha não vale mais. Peça um novo à coordenação.");
    }

    private String text(String name, String token) {
        String greeting = EmailConfirmation.isPlainName(name) ? "Hi, " + name.strip() + "!" : "Hi!";
        return greeting
                + "\n\n"
                + "You've been invited to the Fluveny team panel. To set your password, open the"
                + " link below:\n\n"
                + this.appUrl
                + PATH
                + token
                + "\n\n"
                + "The link works for 7 days and only once.\n\n"
                + "If you weren't expecting this, you can ignore this email.\n\n"
                + "The Fluveny team\n";
    }

    private Instant now() {
        return this.clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    /** O resultado de {@link #invite}. */
    public enum InviteOutcome {
        /** A conta foi criada e o link, enfileirado. */
        INVITED,
        /** O e-mail já tem conta: nada mudou. */
        EMAIL_TAKEN
    }
}
