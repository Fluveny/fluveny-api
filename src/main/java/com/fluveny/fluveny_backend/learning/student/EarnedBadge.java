package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.UnitStructure;
import java.time.Instant;
import java.util.Objects;

/**
 * Um Badge concedido ao Aluno (AD-9, história 3.9), um por {@code (userId, badgeKey)} em {@code
 * badges}. Gravado uma vez e nunca revogado. Nome, {@code mediaKey} e critério são copiados do
 * catálogo na concessão, para que o Badge continue no perfil mesmo que saia do catálogo. É dado
 * pessoal ligado ao {@code userId}.
 *
 * @param versionId a versão publicada da Unidade na concessão
 * @param skippedCount as Atividades puladas da Unidade nessa versão, na concessão do Badge {@code
 *     UNIT_COMPLETED}; 0 nos outros (história 3.15)
 * @param ruleType o {@code rule.type} do catálogo na concessão (história 3.15); nulo nos gravados
 *     antes dela, que são todos {@code UNIT_COMPLETED}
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
        int skippedCount,
        String ruleType) {

    public EarnedBadge {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(badgeKey, "badgeKey");
        Objects.requireNonNull(unitKey, "unitKey");
    }

    /** Se é o Badge da conclusão da Unidade ({@code UNIT_COMPLETED}, ou gravado antes da 3.15). */
    public boolean unitCompleted() {
        return this.ruleType == null || UnitStructure.Badge.UNIT_COMPLETED.equals(this.ruleType);
    }

    /** Sem o {@code userId}. */
    @Override
    public String toString() {
        return "EarnedBadge[badgeKey=" + this.badgeKey + ", unitKey=" + this.unitKey + "]";
    }
}
