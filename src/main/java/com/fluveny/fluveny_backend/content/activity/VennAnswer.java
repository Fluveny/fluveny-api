package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Answer do Diagrama de Venn ({@code $defs.answer} de {@code venn.schema.json}, história 3.11): a
 * área de cada item posto. Item fora de {@code placements} está fora das áreas (nenhum dos dois
 * gosta), e a lista vazia vale. No {@code expected}, as áreas certas, sem os itens que ficam fora.
 */
@JsonTypeName(VennActivity.TYPE)
@Schema(name = "VennAnswer")
public record VennAnswer(
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = VennActivity.TYPE)
                String type,
        @ArraySchema(
                        maxItems = 8,
                        arraySchema =
                                @Schema(
                                        requiredMode = RequiredMode.REQUIRED,
                                        description =
                                                "Os itens postos e a área de cada um. Item"
                                                        + " desconhecido ou repetido e área fora"
                                                        + " do enum são 400 INVALID_ANSWER."))
                List<VennPlacement> placements)
        implements Answer {

    public VennAnswer {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(placements, "placements");
    }
}
