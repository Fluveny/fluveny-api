package com.fluveny.fluveny_backend.learning.visitor;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * O Resultado de uma conclusão (história 1.12): sem XP.
 *
 * @param receipt o recibo da primeira conclusão ou Tentativa do aparelho na Atividade; ausente nas
 *     seguintes
 * @param modelAnswer a resposta-modelo da Resposta Livre (história 1.18), crua: o App renderiza com
 *     as Variáveis do Aluno. Só na conclusão {@code VIEWED} de um {@code free}, inclusive na
 *     repetição, sem recibo
 * @param newBadges os Badges que a primeira conclusão concedeu ao Aluno (história 3.15) ou que o
 *     Visitante ganharia com a conta (história 3.16, só na que gravou a primeira do aparelho);
 *     ausente sem Badge novo e no reenvio
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "CompletionResult")
public record CompletionResult(
        @Schema(requiredMode = RequiredMode.REQUIRED) Outcome outcome,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "0") int xpAwarded,
        String receipt,
        @Schema(
                        description =
                                "A resposta-modelo da Resposta Livre, crua (pode ter {name}). Só"
                                        + " na conclusão VIEWED de um free, também na repetição.")
                ContentText modelAnswer,
        @Schema(
                        description =
                                "Os Badges que esta conclusão concedeu ao Aluno (só a primeira"
                                        + " grava) ou, no Visitante, os que a primeira do"
                                        + " aparelho cumpriu e que só ficam salvos com a conta"
                                        + " (a migração concede); ausente sem Badge novo e no"
                                        + " reenvio.")
                List<NewBadge> newBadges) {

    /** Resultado sem resposta-modelo: todo Tipo, menos a Resposta Livre. */
    public CompletionResult(Outcome outcome, int xpAwarded, String receipt) {
        this(outcome, xpAwarded, receipt, null, null);
    }

    /** Sem Badge novo. */
    public CompletionResult(
            Outcome outcome, int xpAwarded, String receipt, ContentText modelAnswer) {
        this(outcome, xpAwarded, receipt, modelAnswer, null);
    }

    /** O mesmo Resultado com os Badges novos; lista vazia vira ausente. */
    public CompletionResult withNewBadges(List<NewBadge> badges) {
        return new CompletionResult(
                this.outcome,
                this.xpAwarded,
                this.receipt,
                this.modelAnswer,
                (badges == null || badges.isEmpty()) ? null : List.copyOf(badges));
    }
}
