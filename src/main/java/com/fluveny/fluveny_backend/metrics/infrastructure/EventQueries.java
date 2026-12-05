package com.fluveny.fluveny_backend.metrics.infrastructure;

import com.fluveny.fluveny_backend.metrics.EventType;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Leitura de {@code events} para os indicadores (história 5.1, AD-14): contagens e agregações por
 * intervalo de {@code occurredAt}, sempre meio aberto ({@code [from, to)}). Separada do {@link
 * EventStore}, que continua só de escrita. Os identificadores ({@code metricsId}) só circulam
 * dentro de {@code metrics}, para cruzar eventos do mesmo Aluno; nunca saem numa resposta.
 */
public interface EventQueries {

    /**
     * Os eventos do tipo no intervalo cujos campos têm exatamente os valores dados (vazio: todos).
     */
    long count(EventType type, Instant from, Instant to, Map<String, Object> equals);

    /** Os eventos do tipo no intervalo que têm o campo {@code field}. */
    long countHaving(EventType type, Instant from, Instant to, String field);

    /** Os valores distintos de {@code field} nos eventos do tipo no intervalo que o têm. */
    long countDistinct(EventType type, Instant from, Instant to, String field);

    /**
     * Os dias distintos, no fuso dado, com evento do tipo, somados por Aluno ({@code metricsId}).
     */
    DaysPerStudent daysPerStudent(EventType type, Instant from, Instant to, ZoneId zone);

    /** Os {@code STUDENT_REGISTERED} do intervalo: o {@code metricsId} e a hora. */
    List<Occurrence> registrations(Instant from, Instant to);

    /**
     * As horas dos eventos do tipo, por {@code metricsId}, só dos Alunos dados e só no intervalo.
     */
    Map<String, List<Instant>> occurrences(
            EventType type, Collection<String> metricsIds, Instant from, Instant to);

    /** Quantos eventos do tipo no intervalo têm cada valor inteiro de {@code field}. */
    Map<Integer, Long> histogram(EventType type, Instant from, Instant to, String field);

    /**
     * Os Alunos ({@code metricsId}) com {@code ACTIVITY_STARTED} na Unidade, por {@code
     * activityKey}, de qualquer versão (história 5.2). Uma Atividade iniciada só por Visitantes
     * entra com o conjunto vazio.
     */
    Map<String, Set<String>> startersByActivity(String unitKey);

    /**
     * Os {@code ACTIVITY_COMPLETED} de Alunos na Unidade, somados por {@code activityKey}, de
     * qualquer versão (história 5.2).
     */
    Map<String, Completions> completionsByActivity(String unitKey);

    /**
     * O último {@code ACTIVITY_STARTED} de cada Aluno dado, em qualquer Unidade (história 5.2).
     * Quem não tem nenhum fica de fora.
     */
    Map<String, Start> lastStarts(Collection<String> metricsIds);

    /**
     * A hora do último {@code ACTIVITY_COMPLETED} de cada Aluno dado na Unidade, por {@code
     * activityKey} (história 5.2): {@code metricsId → activityKey → hora}.
     */
    Map<String, Map<String, Instant>> lastCompletions(
            String unitKey, Collection<String> metricsIds);

    /**
     * Os Alunos com evento no intervalo e a soma dos dias distintos de cada um.
     *
     * @param students quantos {@code metricsId} distintos
     * @param days a soma, por Aluno, dos dias distintos
     */
    record DaysPerStudent(long students, long days) {}

    /** Um evento de um Aluno: o {@code metricsId} e a hora. */
    record Occurrence(String metricsId, Instant at) {}

    /**
     * As conclusões de Alunos de uma Atividade.
     *
     * @param activityType o Tipo da Atividade, como gravado na conclusão
     * @param firsts as primeiras conclusões ({@code firstAttempt=true})
     * @param graded as primeiras com {@code outcome=GRADED} e {@code resultPct}
     * @param resultPctSum a soma do {@code resultPct} dessas
     * @param gradedBelow100 dessas, as com {@code resultPct < 100}
     * @param extraHelp as primeiras com {@code extraHelp=true}
     * @param skipped as primeiras com {@code outcome=SKIPPED}
     */
    record Completions(
            String activityType,
            long firsts,
            long graded,
            long resultPctSum,
            long gradedBelow100,
            long extraHelp,
            long skipped) {}

    /** Um {@code ACTIVITY_STARTED}: a Unidade, a Atividade e a hora. */
    record Start(String unitKey, String activityKey, Instant at) {}
}
