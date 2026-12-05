package com.fluveny.fluveny_backend.learning.student;

import java.util.List;

/**
 * Coleção {@code badges} (dona: {@code learning}, AD-9, história 3.9): um documento por {@code
 * (userId, badgeKey)}, com índice único e sem TTL. Nada revoga um Badge.
 */
public interface BadgeStore {

    /**
     * Grava o Badge se o Aluno ainda não o tem. Com o Badge já gravado, devolve {@code false} sem
     * lançar. Na corrida com outra gravação: fora de transação, o perdedor devolve {@code false};
     * dentro de uma, a chave duplicada lança (ela aborta a transação no servidor).
     *
     * @return {@code true} se esta chamada gravou; {@code false} se o Badge já existia (nada muda)
     */
    boolean insertIfAbsent(EarnedBadge badge);

    /** Os Badges do Aluno, pela ordem da concessão. */
    List<EarnedBadge> findByUser(String userId);

    /** Apaga todos os Badges do Aluno (a exclusão da conta, história 2.10). */
    void deleteAllFor(String userId);
}
