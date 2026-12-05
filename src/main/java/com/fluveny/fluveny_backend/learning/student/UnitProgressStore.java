package com.fluveny.fluveny_backend.learning.student;

import java.time.Instant;
import java.util.List;

/**
 * Coleção {@code unit_progress} (dona: {@code learning}, AD-9, histórias 2.5 e 3.9): um documento
 * por {@code (userId, unitKey)}, com índice único e sem TTL.
 */
public interface UnitProgressStore {

    /**
     * Grava a conclusão do Estágio se ela ainda não está lá; seguro sob corrida.
     *
     * @return {@code true} se esta chamada gravou; {@code false} se a conclusão já existia (nada
     *     muda)
     */
    boolean completeStage(
            String userId, String unitKey, String stageKey, String versionId, Instant completedAt);

    /**
     * Grava a conclusão da Unidade (história 3.9) se ela ainda não está lá; o documento já existe,
     * com as conclusões de Estágio. Não usa {@code upsert}: roda na transação da conclusão, e uma
     * chave duplicada abortaria a transação.
     *
     * @return {@code true} se esta chamada gravou; {@code false} se a conclusão já existia (nada
     *     muda) ou se não há documento
     */
    boolean completeUnit(
            String userId, String unitKey, String versionId, Instant completedAt, int skippedCount);

    /** Todas as Unidades do Aluno com alguma conclusão. */
    List<UnitProgress> findByUser(String userId);

    /** Apaga todos os registros do Aluno (a exclusão da conta, história 2.10). */
    void deleteAllFor(String userId);
}
