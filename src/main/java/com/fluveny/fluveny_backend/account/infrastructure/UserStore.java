package com.fluveny.fluveny_backend.account.infrastructure;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.ProfileChange;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Coleção {@code users} (dona: {@code account}, AD-13). Só {@code account} chama. */
public interface UserStore {

    /**
     * Grava a conta nova.
     *
     * @return o id gravado; vazio se o e-mail já tem conta (o índice único decide, inclusive em
     *     dois cadastros ao mesmo tempo)
     */
    Optional<String> insert(User user);

    /** A conta do id; vazio se não existe ou o id não é válido. */
    Optional<User> findById(String id);

    /** A conta do e-mail já normalizado (trim e minúsculas); vazio se não existe. */
    Optional<User> findByEmail(String email);

    /** As contas do papel, em qualquer status (o primeiro Administrador, história 4.1). */
    List<User> findByRole(Role role);

    /** As contas da equipe ({@code ADMIN} e {@code CONTENT_CREATOR}), em qualquer status (4.3). */
    List<User> findStaff();

    /**
     * A guarda do último Administrador ativo (história 4.3, FR-32): numa só escrita, marca ({@code
     * $inc adminGuard}) todas as contas {@code ADMIN} {@code ACTIVE}, inclusive a que vai ser
     * desativada. Dentro da transação da desativação, duas desativações simultâneas de
     * Administradores escrevem nos mesmos documentos, na mesma ordem, e o Mongo recusa a segunda
     * com conflito de escrita; refeita, ela já vê a primeira. Não é uma checagem prévia: a contagem
     * é a da própria escrita.
     *
     * @return quantas contas foram marcadas: os Administradores ativos, com o alvo
     */
    long guardActiveAdmins();

    /**
     * Muda o status da conta da equipe de {@code from} para {@code to}, numa atualização
     * condicional (história 4.3): só se ela é {@code ADMIN} ou {@code CONTENT_CREATOR} e ainda está
     * em {@code from}. Para {@code DEACTIVATED}, tira também a marca de Aprovador de conteúdo
     * (história 8.9) na mesma escrita.
     *
     * @return {@code true} se a conta cumpria as condições e mudou
     */
    boolean changeStaffStatus(String id, AccountStatus from, AccountStatus to);

    /**
     * Marca ou desmarca a conta como Aprovadora de conteúdo (história 8.9, AD-12), numa atualização
     * condicional: só se ela é {@code ADMIN} ou {@code CONTENT_CREATOR} e está {@code ACTIVE} ou
     * {@code INVITED}. Repetir o mesmo valor conta como sucesso.
     *
     * @return {@code true} se a conta cumpria as condições
     */
    boolean setContentApprover(String id, boolean contentApprover);

    /**
     * Ativa a conta convidada (história 4.1): numa só atualização condicional, só se ela ainda está
     * {@code INVITED} e com o e-mail {@code email}, grava o hash da senha, o status {@code ACTIVE}
     * e o {@code emailVerifiedAt} (o link do e-mail prova o endereço). Não é a {@link
     * #updatePasswordHash}, que só vale para conta {@code ACTIVE}.
     *
     * @return {@code true} se a conta cumpria as duas condições e foi ativada
     */
    boolean activateInvited(String id, String email, String passwordHash, Instant verifiedAt);

    /**
     * Grava o {@code emailVerifiedAt}, só se o e-mail da conta ainda é {@code email} e se ela ainda
     * não estava confirmada (a primeira confirmação fica; repetir não muda nada).
     *
     * @return {@code true} se a conta tem esse e-mail e agora está confirmada
     */
    boolean markEmailVerified(String id, String email, Instant verifiedAt);

    /**
     * Grava o hash da senha nova (a redefinição, história 2.8), só se a conta ainda está {@code
     * ACTIVE}, com o e-mail confirmado e com o e-mail {@code email}: a desativação ou a troca de
     * e-mail depois do pedido fecham o link.
     *
     * @return {@code true} se a conta cumpria as três condições e o hash foi gravado
     */
    boolean updatePasswordHash(String id, String email, String passwordHash);

    /**
     * Grava os campos presentes da troca de perfil (histórias 2.9, 3.2 e 3.4), se a conta é um
     * Aluno {@code ACTIVE}; nome e país nulos saem do documento. No avatar, cada campo com valor
     * vai por cima do anterior ({@code avatar.<campo>}) e os nulos não mudam; nos gostos, cada item
     * vai por cima do anterior ({@code likes.<itemKey>}) e os outros ficam.
     *
     * @return {@code false} se a conta não existe ou não é um Aluno ativo
     */
    boolean updateProfile(String id, ProfileChange change);

    /**
     * Troca o hash da senha (a troca com a senha atual, história 2.9), só se a conta ainda está
     * {@code ACTIVE} e com o hash {@code currentHash}: duas trocas ao mesmo tempo não se sobrepõem.
     *
     * @return {@code true} se o hash foi trocado
     */
    boolean replacePasswordHash(String id, String currentHash, String newHash);

    /**
     * Grava o e-mail novo pedido na troca (história 2.9), se a conta está {@code ACTIVE}.
     *
     * @return {@code false} se a conta não existe ou não está {@code ACTIVE}
     */
    boolean setPendingEmail(String id, String pendingEmail);

    /**
     * Numa só atualização condicional, troca o {@code email} pelo {@code pendingEmail}, se ele
     * ainda é {@code pendingEmail} e a conta está {@code ACTIVE}; zera o {@code pendingEmail} e
     * grava o {@code emailVerifiedAt}. O índice único do e-mail decide a corrida.
     */
    PromotionResult promotePendingEmail(String id, String pendingEmail, Instant verifiedAt);

    /** Zera o {@code pendingEmail}, se ele ainda é {@code pendingEmail}. */
    void clearPendingEmail(String id, String pendingEmail);

    /**
     * Grava o {@code deletionRequestedAt} (a exclusão, história 2.10), só se ele ainda é nulo e a
     * conta é um Aluno {@code ACTIVE}.
     *
     * @return {@code true} se esta chamada marcou; {@code false} se a conta não existe, já estava
     *     marcada (outra exclusão no meio) ou não é um Aluno ativo
     */
    boolean markDeletionRequested(String id, Instant requestedAt);

    /** Apaga o documento da conta: perfil, Variáveis e o vínculo do {@code metricsId}. */
    void delete(String id);

    /** O resultado de {@link #promotePendingEmail}. */
    enum PromotionResult {
        /** O e-mail novo é o da conta, já confirmado. */
        PROMOTED,
        /** A conta não tem mais esse e-mail pendente (ou não está ativa): nada mudou. */
        NOT_PENDING,
        /** Outra conta já tem o e-mail novo: nada mudou. */
        TAKEN
    }

    /**
     * Para o carregador local: cria a conta do e-mail ou atualiza senha, nome, pronomes, papel,
     * status, país e {@code emailVerifiedAt} dela (o {@code contentApprover} só na criação, e só
     * quando {@code true}), zera o {@code pendingEmail}, sem trocar o {@code metricsId} nem o
     * {@code createdAt}.
     */
    void upsertByEmail(User user);
}
