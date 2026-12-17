package com.fluveny.fluveny_backend.content.draft;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Coleção {@code unit_drafts} (dona: {@code content}): o rascunho de cada Unidade (AD-4). */
public interface UnitDraftStore {

    /**
     * Grava todas as partes numa transação.
     *
     * @return {@code false} se alguma já existia (aí nada é gravado)
     */
    boolean insertAll(List<UnitDraftEntry> entries);

    /** Todas as partes do rascunho da Unidade, em qualquer ordem. */
    List<UnitDraftEntry> findByUnit(String unitKey);

    /** A parte {@link DraftKind#UNIT} de cada rascunho. */
    List<UnitDraftEntry> findUnits();

    Optional<UnitDraftEntry> findById(String id);

    /** Se a Unidade tem rascunho. */
    boolean exists(String unitKey);

    /**
     * Troca o JSON da parte só se a revisão gravada for {@code expectedRevision}, numa operação
     * atômica do Mongo; a revisão sobe 1.
     *
     * @return a parte gravada, ou vazio se ela não existe ou a revisão é outra
     */
    Optional<UnitDraftEntry> updateIfRevision(
            String id, long expectedRevision, String json, String updatedBy, Instant updatedAt);

    /**
     * Troca o catálogo de mídia da parte {@link DraftKind#UNIT} (história 8.6) só se a revisão
     * gravada for {@code expectedRevision}, numa operação atômica do Mongo; a revisão sobe 1 e o
     * JSON da Unidade não muda.
     *
     * @return a parte gravada, ou vazio se ela não existe ou a revisão é outra
     */
    Optional<UnitDraftEntry> updateMediaIfRevision(
            String id, long expectedRevision, String media, String updatedBy, Instant updatedAt);

    /**
     * Cria um Estágio (história 8.2), numa transação: troca o JSON da Unidade (com o {@code
     * stageKey} novo no fim de {@code stages}) só se a revisão dela for {@code unitRevision},
     * subindo-a 1, e insere o Estágio.
     *
     * @return a Unidade gravada, ou vazio se a revisão da Unidade é outra ou o Estágio já existia
     *     (aí nada é gravado)
     */
    Optional<UnitDraftEntry> insertStage(
            UnitDraftEntry stage,
            long unitRevision,
            String unitJson,
            String updatedBy,
            Instant updatedAt);

    /**
     * Remove um Estágio (história 8.2), numa transação: apaga o Estágio só se a revisão dele for
     * {@code stageRevision}, apaga as Atividades {@code activityKeys} da Unidade e troca o JSON da
     * Unidade (sem o Estágio em {@code stages}) só se a revisão dela for {@code unitRevision},
     * subindo-a 1. Se algo diverge, nada muda.
     */
    StageRemoval removeStage(
            String unitKey,
            String stageKey,
            long stageRevision,
            List<String> activityKeys,
            long unitRevision,
            String unitJson,
            String updatedBy,
            Instant updatedAt);

    /**
     * Cria uma Atividade (história 8.3), numa transação: troca o JSON do Estágio (com o {@code
     * activityKey} novo no fim de {@code activities}) só se a revisão dele for {@code
     * stageRevision}, subindo-a 1, e insere a Atividade.
     *
     * @return o Estágio gravado, ou vazio se a revisão do Estágio é outra ou a Atividade já existia
     *     (aí nada é gravado)
     */
    Optional<UnitDraftEntry> insertActivity(
            UnitDraftEntry activity,
            String stageKey,
            long stageRevision,
            String stageJson,
            String updatedBy,
            Instant updatedAt);

    /**
     * Remove uma Atividade (história 8.3), numa transação: apaga a Atividade só se a revisão dela
     * for {@code activityRevision} e troca o JSON do Estágio (sem a Atividade em {@code
     * activities}) só se a revisão dele for {@code stageRevision}, subindo-a 1. Se algo diverge,
     * nada muda.
     */
    ActivityRemoval removeActivity(
            String unitKey,
            String stageKey,
            String activityKey,
            long activityRevision,
            long stageRevision,
            String stageJson,
            String updatedBy,
            Instant updatedAt);

    /**
     * O resultado de {@link #removeActivity}.
     *
     * @param outcome o que aconteceu
     * @param stage o Estágio gravado, só com {@link Outcome#REMOVED}
     */
    record ActivityRemoval(Outcome outcome, UnitDraftEntry stage) {

        /** O que a remoção fez. */
        public enum Outcome {
            /** A Atividade saiu, e o Estágio foi gravado. */
            REMOVED,
            /** A Atividade não existe ou tem outra revisão: nada mudou. */
            ACTIVITY_CHANGED,
            /** O Estágio tem outra revisão: nada mudou. */
            STAGE_CHANGED
        }
    }

    /**
     * O resultado de {@link #removeStage}.
     *
     * @param outcome o que aconteceu
     * @param removedActivities quantas Atividades saíram (0 se nada mudou)
     * @param unit a Unidade gravada, só com {@link Outcome#REMOVED}
     */
    record StageRemoval(Outcome outcome, long removedActivities, UnitDraftEntry unit) {

        /** O que a remoção fez. */
        public enum Outcome {
            /** O Estágio e as Atividades saíram, e a Unidade foi gravada. */
            REMOVED,
            /** O Estágio não existe ou tem outra revisão: nada mudou. */
            STAGE_CHANGED,
            /** A Unidade tem outra revisão: nada mudou. */
            UNIT_CHANGED
        }
    }
}
