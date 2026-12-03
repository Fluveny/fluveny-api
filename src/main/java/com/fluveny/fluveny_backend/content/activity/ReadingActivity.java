package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Leitura ({@code activities/reading.schema.json}, FR-22, história 3.3): Tipo expositivo em uma de
 * três formas, {@code paragraphs} (texto corrido, com {@code signature} opcional), {@code posters}
 * (cartazes, um por vez) ou {@code entries} (verbetes de dicionário). Exatamente uma das listas, e
 * {@code signature} só com {@code paragraphs}: o {@code ContentValidator} confere ({@code
 * READING_SHAPE_MISMATCH}). Sem Answer, sem segredo e sem XP. A conclusão é {@code VIEWED}.
 */
@JsonTypeName(ReadingActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ReadingActivity")
public record ReadingActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 12,
                        arraySchema =
                                @Schema(
                                        description =
                                                "Forma texto corrido: os parágrafos, na"
                                                        + " ordem."))
                List<ContentText> paragraphs,
        @Schema(
                        description =
                                "A assinatura do texto corrido (o App mostra \"— \" +"
                                        + " assinatura). Só com paragraphs.")
                ContentText signature,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 8,
                        arraySchema = @Schema(description = "Forma cartazes: um cartaz por vez."))
                List<ReadingPoster> posters,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 12,
                        arraySchema = @Schema(description = "Forma dicionário: os verbetes."))
                List<ReadingEntry> entries)
        implements Activity {

    public ReadingActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "reading";
}
