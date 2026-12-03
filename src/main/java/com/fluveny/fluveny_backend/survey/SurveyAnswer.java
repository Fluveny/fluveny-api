package com.fluveny.fluveny_backend.survey;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A resposta da pesquisa de satisfação (história 3.10, FR-34): as duas notas de 1 a 5 e o
 * comentário opcional. O dono vem só da sessão. Corpo fechado: campo desconhecido dá {@code 400}.
 *
 * @param confidence a concordância com "I feel more confident introducing myself in English.", de 1
 *     a 5
 * @param overall a nota geral da Unidade, de 1 a 5
 * @param comment o comentário, texto puro; sem espaços nas pontas, e vazio vale como ausente
 */
@Schema(name = "SurveyAnswer", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record SurveyAnswer(
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "1", maximum = "5")
                @NotNull
                @Min(1)
                @Max(5)
                Integer confidence,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "1", maximum = "5")
                @NotNull
                @Min(1)
                @Max(5)
                Integer overall,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        maxLength = SurveyAnswer.COMMENT_MAX,
                        description =
                                "Texto puro, opcional. Os espaços das pontas saem; vazio vale como"
                                        + " ausente. Nunca vai para os eventos.")
                @Size(max = SurveyAnswer.COMMENT_MAX)
                String comment) {

    /** O tamanho máximo do comentário [ASSUMPTION]. */
    public static final int COMMENT_MAX = 1000;

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Nunca o comentário no log. */
    @Override
    public String toString() {
        return "SurveyAnswer[confidence=" + this.confidence + ", overall=" + this.overall + "]";
    }
}
