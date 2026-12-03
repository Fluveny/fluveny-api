package com.fluveny.fluveny_backend.learning.student;

import java.time.Instant;
import java.util.Objects;

/**
 * Um Badge concedido ao Aluno (AD-9, história 3.9), um por {@code (userId, badgeKey)} em {@code
 * badges}. Gravado uma vez e nunca revogado. Nome, {@code mediaKey} e critério são copiados do
 * catálogo na concessão, para que o Badge continue no perfil mesmo que saia do catálogo. É dado
 * pessoal ligado ao {@code userId}.
 *
 * @param versionId a versão publicada da Unidade na concessão
 * @param skippedCount as Atividades puladas da Unidade nessa versão, na concessão
 */
public record EarnedBadge(
        String userId,
        String badgeKey,
        String unitKey,
        String versionId,
        String name,
        String mediaKey,
        String criteria,
        Instant earnedAt,
        int skippedCount) {

    public EarnedBadge {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(badgeKey, "badgeKey");
        Objects.requireNonNull(unitKey, "unitKey");
    }

    /** Sem o {@code userId}. */
    @Override
    public String toString() {
        return "EarnedBadge[badgeKey=" + this.badgeKey + ", unitKey=" + this.unitKey + "]";
    }
}
