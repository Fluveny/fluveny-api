package com.fluveny.fluveny_backend.content;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A estrutura ordenada de uma Unidade publicada (história 2.5): a base da posição, da sequência e
 * do painel de {@code learning} (AD-7, AD-9). Sem campo secreto: só chaves, ordem, títulos e o
 * catálogo de Badges.
 *
 * @param versionId a versão publicada
 * @param stages os Estágios na ordem do conteúdo; vazio na Unidade "em breve"
 * @param badges o catálogo de Badges da versão publicada (história 3.9, AD-9); vazio sem {@code
 *     badges[]} no {@code unit.json}
 */
public record UnitStructure(
        String unitKey,
        String versionId,
        int order,
        ContentText title,
        List<Stage> stages,
        List<Badge> badges) {

    public UnitStructure {
        Objects.requireNonNull(unitKey, "unitKey");
        Objects.requireNonNull(versionId, "versionId");
        stages = List.copyOf(stages);
        badges = List.copyOf(badges);
    }

    /** Sem catálogo de Badges. */
    public UnitStructure(
            String unitKey, String versionId, int order, ContentText title, List<Stage> stages) {
        this(unitKey, versionId, order, title, stages, List.of());
    }

    /** Unidade publicada sem Estágios ("em breve"). */
    public boolean comingSoon() {
        return this.stages.isEmpty();
    }

    /**
     * O Badge de conclusão da Unidade (regra {@code UNIT_COMPLETED}) do catálogo da versão
     * publicada; vazio sem ele, e aí a Unidade não conclui (história 3.9).
     */
    public Optional<Badge> unitCompletedBadge() {
        return this.badges.stream()
                .filter(badge -> Badge.UNIT_COMPLETED.equals(badge.ruleType()))
                .findFirst();
    }

    /**
     * Um Estágio da versão publicada.
     *
     * @param activityKeys as Atividades na ordem do conteúdo
     */
    public record Stage(String stageKey, ContentText title, List<String> activityKeys) {

        public Stage {
            Objects.requireNonNull(stageKey, "stageKey");
            activityKeys = List.copyOf(activityKeys);
        }
    }

    /**
     * Um Badge do catálogo da Unidade (AD-9): o texto é o que o Aluno vê, em inglês.
     *
     * @param ruleType o {@code rule.type} ({@code UNIT_COMPLETED} por enquanto)
     */
    public record Badge(
            String badgeKey, String name, String mediaKey, String criteria, String ruleType) {

        /** A regra da conclusão da Unidade. */
        public static final String UNIT_COMPLETED = "UNIT_COMPLETED";

        public Badge {
            Objects.requireNonNull(badgeKey, "badgeKey");
            Objects.requireNonNull(ruleType, "ruleType");
        }
    }
}
