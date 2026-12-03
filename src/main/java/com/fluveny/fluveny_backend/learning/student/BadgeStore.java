package com.fluveny.fluveny_backend.learning.student;

import java.util.List;

/**
 * Coleção {@code badges} (dona: {@code learning}, AD-9, história 3.9): um documento por {@code
 * (userId, badgeKey)}, com índice único e sem TTL. Nada revoga um Badge.
 */
public interface BadgeStore {

    /**
     * Grava o Badge se o Aluno ainda não o tem; seguro sob corrida e dentro de uma transação (não
     * esbarra em chave duplicada quando o Badge já existe).
     *
     * @return {@code true} se esta chamada gravou; {@code false} se o Badge já existia (nada muda)
     */
    boolean insertIfAbsent(EarnedBadge badge);

    /** Os Badges do Aluno, pela ordem da concessão. */
    List<EarnedBadge> findByUser(String userId);

    /** Apaga todos os Badges do Aluno (a exclusão da conta, história 2.10). */
    void deleteAllFor(String userId);
}
