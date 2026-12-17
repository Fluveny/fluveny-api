package com.fluveny.fluveny_backend.content;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import java.util.List;
import java.util.Map;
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
 * @param remoteMedia as imagens {@code remote} do catálogo de mídia da versão, por {@code mediaKey}
 *     (história 8.6); as {@code bundled} ficam de fora
 */
public record UnitStructure(
        String unitKey,
        String versionId,
        int order,
        ContentText title,
        List<Stage> stages,
        List<Badge> badges,
        Map<String, RemoteMedia> remoteMedia) {

    public UnitStructure {
        Objects.requireNonNull(unitKey, "unitKey");
        Objects.requireNonNull(versionId, "versionId");
        stages = List.copyOf(stages);
        badges = List.copyOf(badges);
        remoteMedia = Map.copyOf(remoteMedia);
    }

    /** Sem imagens {@code remote}. */
    public UnitStructure(
            String unitKey,
            String versionId,
            int order,
            ContentText title,
            List<Stage> stages,
            List<Badge> badges) {
        this(unitKey, versionId, order, title, stages, badges, Map.of());
    }

    /** Sem catálogo de Badges. */
    public UnitStructure(
            String unitKey, String versionId, int order, ContentText title, List<Stage> stages) {
        this(unitKey, versionId, order, title, stages, List.of(), Map.of());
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
     * Um Badge do catálogo da Unidade (AD-9): o texto é o que o Aluno vê, em inglês. A regra é da
     * lista fechada da spine (histórias 3.9 e 3.15); quem a avalia é {@code learning}.
     *
     * @param ruleType o {@code rule.type}
     * @param stageKey o {@code rule.stageKey} de {@code STAGE_COMPLETED} e de {@code
     *     STAGE_WITHOUT_FIRST_TRY_ERROR}; nulo nas outras regras e em {@code
     *     STAGE_WITHOUT_FIRST_TRY_ERROR} sem Estágio (qualquer um)
     * @param n o {@code rule.n} das regras de contagem; nulo nas outras
     */
    public record Badge(
            String badgeKey,
            String name,
            String mediaKey,
            String criteria,
            String ruleType,
            String stageKey,
            Integer n) {

        /** Todos os Estágios da Unidade concluídos (FR-28). */
        public static final String UNIT_COMPLETED = "UNIT_COMPLETED";

        /** O Estágio {@code stageKey} concluído. */
        public static final String STAGE_COMPLETED = "STAGE_COMPLETED";

        /** {@code n} Atividades com Acerto na primeira tentativa. */
        public static final String FIRST_TRY_CORRECT_COUNT = "FIRST_TRY_CORRECT_COUNT";

        /** Um Estágio (o {@code stageKey}, ou qualquer um) sem Erro na primeira tentativa. */
        public static final String STAGE_WITHOUT_FIRST_TRY_ERROR = "STAGE_WITHOUT_FIRST_TRY_ERROR";

        /** {@code n} Falas respondidas (não puladas). */
        public static final String SPEECH_ANSWERED_COUNT = "SPEECH_ANSWERED_COUNT";

        /** {@code n} usos do Extra Help. */
        public static final String EXTRA_HELP_COUNT = "EXTRA_HELP_COUNT";

        public Badge {
            Objects.requireNonNull(badgeKey, "badgeKey");
            Objects.requireNonNull(ruleType, "ruleType");
        }

        /** Regra sem parâmetro ({@code UNIT_COMPLETED}). */
        public Badge(
                String badgeKey, String name, String mediaKey, String criteria, String ruleType) {
            this(badgeKey, name, mediaKey, criteria, ruleType, null, null);
        }
    }
}
