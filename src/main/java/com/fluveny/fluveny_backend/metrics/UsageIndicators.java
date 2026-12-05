package com.fluveny.fluveny_backend.metrics;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Os indicadores de uso de um período (história 5.1, FR-33, AD-14), montados só de {@code events}
 * pelo {@link UsageReports}. Nenhum identificador, e-mail ou nome. Porcentagens e médias têm uma
 * casa; com denominador zero, são nulas.
 *
 * @param from o primeiro dia do período (São Paulo)
 * @param to o último dia do período, inclusivo
 * @param activeFrom o primeiro dia da janela de Alunos ativos: os 7 dias até {@code to}
 * @param successMetrics as métricas de sucesso SM-1 a SM-6
 * @param registrations os cadastros de Aluno
 * @param visitors o modo Visitante
 * @param progress o Progresso dos Alunos
 * @param speech as Atividades de Fala
 * @param survey a pesquisa de satisfação
 */
@Schema(name = "UsageIndicators")
public record UsageIndicators(
        @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate from,
        @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate to,
        @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate activeFrom,
        @Schema(requiredMode = RequiredMode.REQUIRED) SuccessMetrics successMetrics,
        @Schema(requiredMode = RequiredMode.REQUIRED) Registrations registrations,
        @Schema(requiredMode = RequiredMode.REQUIRED) Visitors visitors,
        @Schema(requiredMode = RequiredMode.REQUIRED) Progress progress,
        @Schema(requiredMode = RequiredMode.REQUIRED) Speech speech,
        @Schema(requiredMode = RequiredMode.REQUIRED) Survey survey) {

    /**
     * As métricas de sucesso do PRD.
     *
     * @param sm1UnitWithin30DaysPct aproximação da SM-1: dos Alunos cadastrados no período, a % com
     *     {@code UNIT_COMPLETED} em até 30 dias do cadastro
     * @param sm2VisitorConversionPct cadastros vindos do Visitante ÷ Visitantes que concluíram o
     *     Estágio 1 no período, em %
     * @param sm3Registrations Alunos cadastrados no período (número)
     * @param sm4ReturnPct dos Alunos cadastrados no período, a % com Atividade concluída em ao
     *     menos 2 dias distintos nos 7 primeiros dias do cadastro
     * @param sm5SpeechAnsweredPct Falas respondidas ÷ (respondidas + puladas), em %
     * @param sm6ConfidencePct a % de respostas de confiança 4 ou 5
     */
    @Schema(name = "UsageSuccessMetrics")
    public record SuccessMetrics(
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double sm1UnitWithin30DaysPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double sm2VisitorConversionPct,
            @Schema(requiredMode = RequiredMode.REQUIRED) long sm3Registrations,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double sm4ReturnPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double sm5SpeechAnsweredPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double sm6ConfidencePct) {}

    /**
     * @param students {@code STUDENT_REGISTERED} no período
     * @param fromVisitor os que vieram do Visitante ({@code fromVisitor=true})
     */
    @Schema(name = "UsageRegistrations")
    public record Registrations(
            @Schema(requiredMode = RequiredMode.REQUIRED) long students,
            @Schema(requiredMode = RequiredMode.REQUIRED) long fromVisitor) {}

    /**
     * @param sessions {@code VISITOR_SESSION_STARTED} no período
     * @param stage1Completions Visitantes distintos com {@code STAGE_COMPLETED} no período
     */
    @Schema(name = "UsageVisitors")
    public record Visitors(
            @Schema(requiredMode = RequiredMode.REQUIRED) long sessions,
            @Schema(requiredMode = RequiredMode.REQUIRED) long stage1Completions) {}

    /**
     * @param activeStudents Alunos distintos com Atividade concluída nos 7 dias até o fim do
     *     período
     * @param stageCompletions {@code STAGE_COMPLETED} de Alunos no período
     * @param unitCompletions {@code UNIT_COMPLETED} no período
     * @param averageActivityDays a média de dias distintos com Atividade concluída entre os Alunos
     *     que concluíram alguma no período
     */
    @Schema(name = "UsageProgress")
    public record Progress(
            @Schema(requiredMode = RequiredMode.REQUIRED) long activeStudents,
            @Schema(requiredMode = RequiredMode.REQUIRED) long stageCompletions,
            @Schema(requiredMode = RequiredMode.REQUIRED) long unitCompletions,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double averageActivityDays) {}

    /**
     * Toda conclusão de Fala no período, inclusive ao refazer.
     *
     * @param answered as respondidas ({@code GRADED})
     * @param skipped as puladas ({@code SKIPPED}, "Não posso falar agora")
     */
    @Schema(name = "UsageSpeech")
    public record Speech(
            @Schema(requiredMode = RequiredMode.REQUIRED) long answered,
            @Schema(requiredMode = RequiredMode.REQUIRED) long skipped) {}

    /**
     * @param responses {@code SURVEY_ANSWERED} no período
     * @param averageConfidence a média da nota de confiança
     * @param averageOverall a média da nota geral
     * @param confidence quantas respostas deram cada nota de confiança, de 1 a 5
     * @param overall quantas respostas deram cada nota geral, de 1 a 5
     */
    @Schema(name = "UsageSurvey")
    public record Survey(
            @Schema(requiredMode = RequiredMode.REQUIRED) long responses,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double averageConfidence,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double averageOverall,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScoreCount> confidence,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ScoreCount> overall) {}

    /**
     * @param score a nota, de 1 a 5
     * @param count quantas respostas a deram
     */
    @Schema(name = "UsageScoreCount")
    public record ScoreCount(
            @Schema(requiredMode = RequiredMode.REQUIRED) int score,
            @Schema(requiredMode = RequiredMode.REQUIRED) long count) {}
}
