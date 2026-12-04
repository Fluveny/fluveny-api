package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * As frases de comparação de um item do Diagrama de Venn (história 3.11), uma por área certa, para
 * o bloco "Your comparison". Vêm do conteúdo (o código não conjuga) e as quatro aparecem juntas,
 * então não entregam a resposta. Não têm segredo.
 */
@Schema(name = "VennSentences")
public record VennSentences(
        @Schema(requiredMode = RequiredMode.REQUIRED, description = "Os dois gostam.")
                ContentText both,
        @Schema(requiredMode = RequiredMode.REQUIRED, description = "Só o aluno gosta.")
                ContentText student,
        @Schema(requiredMode = RequiredMode.REQUIRED, description = "Só Alex gosta.")
                ContentText alex,
        @Schema(requiredMode = RequiredMode.REQUIRED, description = "Nenhum dos dois gosta.")
                ContentText neither) {

    public VennSentences {
        Objects.requireNonNull(both, "both");
        Objects.requireNonNull(student, "student");
        Objects.requireNonNull(alex, "alex");
        Objects.requireNonNull(neither, "neither");
    }
}
