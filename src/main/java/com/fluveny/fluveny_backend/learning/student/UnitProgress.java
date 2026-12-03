package com.fluveny.fluveny_backend.learning.student;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * As conclusões do Aluno numa Unidade (AD-9, histórias 2.5 e 3.9), um documento por {@code (userId,
 * unitKey)} em {@code unit_progress}: as de Estágio e a da Unidade. Cada conclusão é gravada uma
 * vez e nunca reescrita nem apagada. É dado pessoal ligado ao {@code userId}.
 *
 * @param stages as conclusões por {@code stageKey}
 * @param completion a conclusão da Unidade (história 3.9); nula enquanto ela não conclui
 */
public record UnitProgress(
        String userId,
        String unitKey,
        Map<String, StageCompletion> stages,
        UnitCompletion completion) {

    public UnitProgress {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(unitKey, "unitKey");
        stages = Map.copyOf(stages);
    }

    /** Sem a conclusão da Unidade. */
    public UnitProgress(String userId, String unitKey, Map<String, StageCompletion> stages) {
        this(userId, unitKey, stages, null);
    }

    /**
     * Uma conclusão de Estágio.
     *
     * @param versionId a versão publicada quando o Estágio foi concluído
     */
    public record StageCompletion(String versionId, Instant completedAt) {}

    /**
     * A conclusão da Unidade (história 3.9, FR-12).
     *
     * @param versionId a versão publicada quando a Unidade foi concluída
     * @param skippedCount as Atividades {@code SKIPPED} da Unidade nessa versão, na hora da
     *     conclusão
     */
    public record UnitCompletion(String versionId, Instant completedAt, int skippedCount) {}

    /** Sem o {@code userId}. */
    @Override
    public String toString() {
        return "UnitProgress[unitKey="
                + this.unitKey
                + ", stages="
                + this.stages.keySet()
                + ", completed="
                + (this.completion != null)
                + "]";
    }
}
