package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.events.AccountDeactivated;
import com.fluveny.fluveny_backend.platform.events.TransientTransactions;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * As contas da equipe que o Administrador gerencia (história 4.3, FR-32, AD-13): a lista, a criação
 * por convite (o link de definição de senha da 4.1), a desativação e a reativação. {@code team}
 * chama; conta de Aluno nunca entra (some da lista e dá {@code 404} nas mudanças).
 *
 * <p>Criação, desativação e reativação rodam cada uma numa transação Mongo, refeita num erro {@code
 * TransientTransactionError} até {@link TransientTransactions#ATTEMPTS} vezes: a conta e o e-mail
 * do convite (outbox) entram juntos ou nada entra. A desativação muda o status para {@code
 * DEACTIVATED}, apaga todos os links de uso único da conta e publica o {@link AccountDeactivated},
 * que {@code auth} trata na mesma transação encerrando as sessões; se algo falha, nada muda. O
 * último Administrador ativo é protegido por escrita condicional ({@link
 * UserStore#guardActiveAdmins}), não por checagem prévia: duas desativações simultâneas dos dois
 * últimos se chocam no Mongo, e a refeita já vê a outra. A mesma escrita toca o autor (um {@code
 * ADMIN} {@code ACTIVE}): se ele foi desativado no meio, a refeita vê e responde {@code 401
 * ACCOUNT_DEACTIVATED}.
 *
 * <p>Nada de id, nome nem e-mail no log.
 */
@Service
public class StaffAccounts {

    static final String EMAIL_TAKEN = "EMAIL_TAKEN";

    static final String LAST_ACTIVE_ADMIN = "LAST_ACTIVE_ADMIN";

    static final String ACCOUNT_DEACTIVATED = "ACCOUNT_DEACTIVATED";

    /** O limite do nome, depois de aparar os espaços das pontas. */
    static final int NAME_MAX = 60;

    /** A ordem do português, sem caixa nem acento ({@link Collator#PRIMARY}). */
    private static final Comparator<Object> PT_BR = ptBr();

    /** A ordem da lista: nome (pt-BR, sem caixa nem acento; sem nome por último), depois e-mail. */
    static final Comparator<TeamAccount> ORDER =
            Comparator.comparing(TeamAccount::name, Comparator.nullsLast(PT_BR))
                    .thenComparing(TeamAccount::email, PT_BR)
                    .thenComparing(TeamAccount::email);

    private final UserStore users;

    private final AccountSetup setup;

    private final ApplicationEventPublisher events;

    private final TransactionTemplate transaction;

    StaffAccounts(
            UserStore users,
            AccountSetup setup,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager) {
        this.users = users;
        this.setup = setup;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** As contas {@code ADMIN} e {@code CONTENT_CREATOR}, em qualquer status, na {@link #ORDER}. */
    public List<TeamAccount> list() {
        return this.users.findStaff().stream()
                .map(StaffAccounts::toAccount)
                .flatMap(Optional::stream)
                .sorted(ORDER)
                .toList();
    }

    /**
     * Cria a conta {@code INVITED} e enfileira o link de definição de senha (7 dias), pelo convite
     * da 4.1, numa transação: a conta, o link e o e-mail entram juntos.
     *
     * @param name obrigatório; espaços nas pontas saem, e o limite de {@link #NAME_MAX} vale depois
     * @throws ApiException {@code 400 VALIDATION_FAILED} se o nome aparado é vazio ou passa de
     *     {@link #NAME_MAX}; {@code 409 EMAIL_TAKEN} se o e-mail já tem conta, de qualquer papel:
     *     nada é gravado nem enviado
     */
    public TeamAccount create(String name, String email, StaffRole role) {
        String stripped = (name == null) ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > NAME_MAX) {
            throw RegisterStudent.invalid("name", "Nome obrigatório, até 60 caracteres.");
        }
        return TransientTransactions.run(
                "Convite da equipe",
                () ->
                        this.transaction.execute(
                                status -> createInTransaction(stripped, email, role)));
    }

    private TeamAccount createInTransaction(String name, String email, StaffRole role) {
        if (this.setup.invite(email, role.role(), name) == AccountSetup.InviteOutcome.EMAIL_TAKEN) {
            throw new ApiException(
                    HttpStatus.CONFLICT, EMAIL_TAKEN, "Já existe uma conta com este e-mail.");
        }
        return this.users
                .findByEmail(RegisterStudent.normalizeEmail(email))
                .flatMap(StaffAccounts::toAccount)
                .orElseThrow(StaffAccounts::notFound);
    }

    /**
     * Desativa a conta da equipe: {@code DEACTIVATED}, sem links de uso único e sem sessões. Quem
     * chama confere que não é a própria conta. Na transação (e em cada refeita), nesta ordem: o
     * alvo, o último Administrador ativo e o autor.
     *
     * @param actorId o Administrador da sessão
     * @throws ApiException {@code 404 NOT_FOUND} se a conta não existe, é de Aluno ou já está
     *     desativada; {@code 409 LAST_ACTIVE_ADMIN} se é o último Administrador ativo; {@code 401
     *     ACCOUNT_DEACTIVATED} se o autor não é mais um {@code ADMIN} {@code ACTIVE}: nada muda
     */
    public void deactivate(String actorId, String userId) {
        TransientTransactions.run(
                "Desativação",
                () -> this.transaction.execute(status -> deactivateInTransaction(actorId, userId)));
    }

    private Void deactivateInTransaction(String actorId, String userId) {
        User user =
                this.users
                        .findById(userId)
                        .filter(StaffAccounts::isStaff)
                        .filter(found -> found.status() != AccountStatus.DEACTIVATED)
                        .orElseThrow(StaffAccounts::notFound);
        // A escrita toca todos os ADMIN ACTIVE, o alvo e o autor inclusive: a desativação
        // simultânea de um deles se choca com esta, e a refeita lê o estado novo.
        long activeAdmins = this.users.guardActiveAdmins();
        if (user.role() == Role.ADMIN
                && user.status() == AccountStatus.ACTIVE
                && activeAdmins <= 1) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    LAST_ACTIVE_ADMIN,
                    "Não é possível desativar o último Administrador ativo.");
        }
        boolean actorActive =
                this.users
                        .findById(actorId)
                        .filter(actor -> actor.role() == Role.ADMIN)
                        .filter(actor -> actor.status() == AccountStatus.ACTIVE)
                        .isPresent();
        if (!actorActive) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    ACCOUNT_DEACTIVATED,
                    "Sua conta foi desativada. Fale com a coordenação.");
        }
        if (!this.users.changeStaffStatus(user.id(), user.status(), AccountStatus.DEACTIVATED)) {
            throw notFound();
        }
        this.setup.revokeLinks(user.id());
        this.events.publishEvent(new AccountDeactivated(user.id()));
        return null;
    }

    /**
     * Reativa a conta desativada: com senha, volta a {@code ACTIVE} e entra com a mesma senha; sem
     * senha (desativada antes de definir), volta a {@code INVITED} com um link novo. O status e o
     * link entram na mesma transação.
     *
     * @throws ApiException {@code 404 NOT_FOUND} se a conta não existe, é de Aluno ou não está
     *     desativada
     * @throws IllegalStateException se o link novo não pôde ser emitido: nada muda
     */
    public void reactivate(String userId) {
        TransientTransactions.run(
                "Reativação",
                () -> this.transaction.execute(status -> reactivateInTransaction(userId)));
    }

    private Void reactivateInTransaction(String userId) {
        User user =
                this.users
                        .findById(userId)
                        .filter(StaffAccounts::isStaff)
                        .filter(found -> found.status() == AccountStatus.DEACTIVATED)
                        .orElseThrow(StaffAccounts::notFound);
        AccountStatus to =
                (user.passwordHash() == null) ? AccountStatus.INVITED : AccountStatus.ACTIVE;
        if (!this.users.changeStaffStatus(user.id(), AccountStatus.DEACTIVATED, to)) {
            throw notFound();
        }
        if (to == AccountStatus.INVITED && !this.setup.reissue(user.id())) {
            throw new IllegalStateException("O link do convite reativado não foi emitido.");
        }
        return null;
    }

    /**
     * Marca ou desmarca a conta como Aprovadora de conteúdo (história 8.9, AD-12). Vale na próxima
     * requisição da pessoa: a sessão lê a marca da conta a cada requisição.
     *
     * @throws ApiException {@code 404 NOT_FOUND} se a conta não existe, é de Aluno ou está
     *     desativada
     */
    public void setContentApprover(String userId, boolean contentApprover) {
        if (!this.users.setContentApprover(userId, contentApprover)) {
            throw notFound();
        }
    }

    private static boolean isStaff(User user) {
        return StaffRole.of(user.role()).isPresent();
    }

    private static Optional<TeamAccount> toAccount(User user) {
        return StaffRole.of(user.role())
                .map(role ->
                        new TeamAccount(
                                user.id(),
                                (user.name() == null || user.name().isBlank())
                                        ? null
                                        : user.name().strip(),
                                user.email(),
                                role,
                                user.status(),
                                user.contentApprover()));
    }

    private static Comparator<Object> ptBr() {
        Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"));
        collator.setStrength(Collator.PRIMARY);
        return collator;
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.detail());
    }
}
