package com.fluveny.fluveny_backend.survey.infrastructure;

import java.time.Instant;
import java.util.Objects;

/**
 * Um documento de {@code survey_responses} (história 3.10): a resposta de um Aluno, uma só.
 *
 * @param userId o dono, da sessão
 * @param confidence a nota de confiança, de 1 a 5
 * @param overall a nota geral da Unidade, de 1 a 5
 * @param comment o comentário, texto puro sem espaços nas pontas; nulo se ausente
 * @param answeredAt a hora do servidor
 */
public record SurveyResponse(
        String userId, int confidence, int overall, String comment, Instant answeredAt) {

    public SurveyResponse {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(answeredAt, "answeredAt");
    }

    /** Nunca o id nem o comentário no log. */
    @Override
    public String toString() {
        return "SurveyResponse[confidence=" + this.confidence + ", overall=" + this.overall + "]";
    }
}
