package com.fluveny.fluveny_backend.survey;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;

/**
 * Se o Aluno já respondeu a pesquisa de satisfação (história 3.10).
 *
 * @param answered se há resposta gravada
 * @param answeredAt quando a resposta foi gravada (hora do servidor); ausente sem resposta
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "SurveyStatus")
public record SurveyStatus(
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean answered,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        description = "Quando a resposta foi gravada. Ausente sem resposta.")
                Instant answeredAt) {

    static SurveyStatus notAnswered() {
        return new SurveyStatus(false, null);
    }
}
