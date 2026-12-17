package com.fluveny.fluveny_backend.content.draft;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * Um documento de {@code unit_drafts} (AD-4, história 8.1): uma parte do rascunho de uma Unidade,
 * gravada e revisada sozinha. O JSON fica como string para o Mongo não mudar número nem ordem de
 * chave, e o pacote remontado dá o mesmo hash da publicação.
 *
 * @param unitKey a Unidade
 * @param kind a parte
 * @param key o {@code unitKey}, o {@code stageKey} ou o {@code activityKey}
 * @param json o documento da parte: o {@code unit.json}; o Estágio com {@code activities} como
 *     lista de chaves; a Atividade inteira
 * @param media só na {@link DraftKind#UNIT}: o {@code media} do pacote importado, em JSON; {@code
 *     null} nas outras partes
 * @param revision começa em 1 e sobe a cada gravação
 * @param updatedBy o id do usuário da última gravação, ou {@code import}
 * @param updatedAt a hora da última gravação
 */
public record UnitDraftEntry(
        String unitKey,
        DraftKind kind,
        String key,
        String json,
        String media,
        long revision,
        String updatedBy,
        Instant updatedAt) {

    /** O autor das partes gravadas pela importação do repositório. */
    public static final String IMPORT = "import";

    public UnitDraftEntry {
        Objects.requireNonNull(unitKey, "unitKey");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(json, "json");
    }

    /** O {@code _id}: {@code <unitKey>:<kind>:<key>}. */
    public String id() {
        return id(this.unitKey, this.kind, this.key);
    }

    /** O {@code _id} de uma parte: {@code <unitKey>:<kind>:<key>}, com o kind em minúsculas. */
    public static String id(String unitKey, DraftKind kind, String key) {
        return unitKey + ":" + kind.name().toLowerCase(Locale.ROOT) + ":" + key;
    }
}
