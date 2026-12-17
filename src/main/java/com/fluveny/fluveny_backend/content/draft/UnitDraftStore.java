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
}
