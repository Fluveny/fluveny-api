package com.fluveny.fluveny_backend.metrics;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * Os indicadores de conteúdo de uma Unidade (história 5.2, FR-31, AD-14), montados só de {@code
 * events} pelo {@link ContentReports}: uma linha por {@code activityKey} com evento na Unidade, de
 * qualquer versão. Nenhum identificador. Porcentagens e médias têm uma casa; com denominador zero,
 * são nulas.
 *
 * @param unitKey a Unidade pedida
 * @param activities as Atividades, na ordem de {@code activityKey}
 */
@Schema(name = "ContentIndicators")
public record ContentIndicators(
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<Activity> activities) {

    /**
     * Os números de uma Atividade, só de eventos de Alunos ({@code metricsId}).
     *
     * @param activityKey a Atividade
     * @param activityType o Tipo, como gravado nas conclusões; nulo sem conclusão
     * @param started Alunos distintos com {@code ACTIVITY_STARTED}
     * @param firstCompletions {@code ACTIVITY_COMPLETED} com {@code firstAttempt=true}
     * @param averageResultPct a média do {@code resultPct} das primeiras conclusões {@code GRADED}
     * @param firstAttemptErrorPct a % das primeiras {@code GRADED} com {@code resultPct < 100}
     * @param abandonmentPct dos Alunos que iniciaram, a % cuja última Atividade iniciada (em
     *     qualquer Unidade) é esta, há 7 dias ou mais, sem conclusão dela depois
     * @param extraHelpPct a % das primeiras conclusões com Extra Help
     * @param cantSpeakPct só na Fala: a % das primeiras conclusões puladas ("Não posso falar
     *     agora"); nula nos outros Tipos
     */
    @Schema(name = "ContentActivityIndicators")
    public record Activity(
            @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) String activityType,
            @Schema(requiredMode = RequiredMode.REQUIRED) long started,
            @Schema(requiredMode = RequiredMode.REQUIRED) long firstCompletions,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double averageResultPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    Double firstAttemptErrorPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double abandonmentPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double extraHelpPct,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true) Double cantSpeakPct) {}
}
