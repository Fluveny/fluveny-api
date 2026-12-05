package com.fluveny.fluveny_backend.learning.visitor;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.content.activity.Answer;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * O Resultado de uma Tentativa (AD-7).
 *
 * @param resultPct de 0 a 100
 * @param expected a resposta certa, só depois de um Acerto ou de "Ver resposta"
 * @param receipt o recibo da primeira Tentativa do aparelho na Atividade (história 1.12); ausente
 *     nas seguintes e no "Ver resposta"
 * @param extraHelp {@code true} nas Tentativas da Resposta Livre (história 1.18), que são do Extra
 *     Help; ausente nos outros Tipos
 * @param newBadges os Badges que a primeira Tentativa concedeu ao Aluno (história 3.15) ou que o
 *     Visitante ganharia com a conta (história 3.16, só na que gravou a primeira do aparelho);
 *     ausente sem Badge novo, no reenvio, no refazer, sem {@code deviceId} e no "Ver resposta"
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "AttemptResult")
public record AttemptResult(
        @Schema(requiredMode = RequiredMode.REQUIRED) Outcome outcome,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "0", maximum = "100") int resultPct,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ItemResult> items,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "0") int xpAwarded,
        Answer expected,
        String receipt,
        @Schema(
                        description =
                                "true nas Tentativas da Resposta Livre (free), que são sempre do"
                                        + " Extra Help; ausente nos outros Tipos.")
                Boolean extraHelp,
        @Schema(
                        description =
                                "Os Badges que esta Tentativa concedeu ao Aluno (só a primeira"
                                        + " grava) ou, no Visitante, os que a primeira do"
                                        + " aparelho cumpriu e que só ficam salvos com a conta"
                                        + " (a migração concede); ausente sem Badge novo, no"
                                        + " reenvio, sem deviceId e no Ver resposta.")
                List<NewBadge> newBadges) {

    /** Sem Badge novo. */
    public AttemptResult(
            Outcome outcome,
            int resultPct,
            List<ItemResult> items,
            int xpAwarded,
            Answer expected,
            String receipt,
            Boolean extraHelp) {
        this(outcome, resultPct, items, xpAwarded, expected, receipt, extraHelp, null);
    }

    /** O mesmo Resultado com os Badges novos; lista vazia vira ausente. */
    public AttemptResult withNewBadges(List<NewBadge> badges) {
        return new AttemptResult(
                this.outcome,
                this.resultPct,
                this.items,
                this.xpAwarded,
                this.expected,
                this.receipt,
                this.extraHelp,
                (badges == null || badges.isEmpty()) ? null : List.copyOf(badges));
    }
}
