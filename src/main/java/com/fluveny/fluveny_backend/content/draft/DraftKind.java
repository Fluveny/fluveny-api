package com.fluveny.fluveny_backend.content.draft;

/** A parte do rascunho que um documento de {@code unit_drafts} guarda (AD-4, história 8.1). */
public enum DraftKind {
    /** O {@code unit.json}, com {@code stages} como lista de chaves, e a mídia importada. */
    UNIT,
    /** Um Estágio, com {@code activities} como lista de {@code activityKey}. */
    STAGE,
    /** Uma Atividade inteira. */
    ACTIVITY
}
