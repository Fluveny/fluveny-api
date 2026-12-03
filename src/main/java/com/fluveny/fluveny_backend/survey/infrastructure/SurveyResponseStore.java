package com.fluveny.fluveny_backend.survey.infrastructure;

import java.util.Optional;

/**
 * Coleção {@code survey_responses} (dona: {@code survey}, história 3.10): uma resposta por Aluno,
 * com índice único em {@code userId} ({@link SurveyIndexes}).
 */
public interface SurveyResponseStore {

    /**
     * Grava a resposta, se o Aluno ainda não tem uma.
     *
     * @return {@code true} se gravou; {@code false} se o Aluno já tinha resposta (a duplicata
     *     esbarra no índice único, inclusive numa gravação simultânea)
     */
    boolean insert(SurveyResponse response);

    /** A resposta do Aluno, se houver. */
    Optional<SurveyResponse> find(String userId);

    /** Apaga a resposta do Aluno (a exclusão da conta). */
    void deleteAllFor(String userId);
}
