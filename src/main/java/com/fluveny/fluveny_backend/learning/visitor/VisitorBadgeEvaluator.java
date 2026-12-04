package com.fluveny.fluveny_backend.learning.visitor;

import java.util.List;
import java.util.UUID;

/**
 * A avaliação dos Badges do Visitante (história 3.16, FR-7): a porta que {@link VisitorAttempts}
 * chama depois de gravar a primeira do aparelho numa Atividade. Fica aqui para que {@code
 * learning.visitor} não dependa de {@code learning.student}, que a implementa com as mesmas regras
 * do Aluno. Não grava nada: o Visitante não tem {@code badges}; a migração concede na conta.
 *
 * <p>Por não gravar, o aviso pode repetir em dois casos raros, aceitos: duas primeiras ao mesmo
 * tempo nas últimas Atividades de um Estágio (cada uma vê a outra no "antes") e uma versão nova
 * que acrescenta Atividade a um Estágio já coberto (a cobertura volta quando ela é feita). Nos dois,
 * a migração concede o Badge uma vez só.
 */
public interface VisitorBadgeEvaluator {

    /**
     * Os Badges do catálogo da versão publicada da Unidade que as primeiras do aparelho cumprem
     * depois desta gravação e não cumpriam antes dela (as mesmas primeiras sem a de {@code
     * activityKey}), na ordem do catálogo. Nunca o {@code UNIT_COMPLETED}.
     *
     * @return vazio sem Badge novo, sem versão publicada ou sem catálogo
     */
    List<NewBadge> newBadges(UUID deviceId, String unitKey, String activityKey);
}
