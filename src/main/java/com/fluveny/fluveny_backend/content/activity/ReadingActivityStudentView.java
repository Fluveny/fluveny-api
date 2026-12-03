package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/** Visão do aluno da Leitura: igual à {@link ReadingActivity}, que não tem segredo. */
@JsonTypeName(ReadingActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ReadingActivityStudentView")
public record ReadingActivityStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = ReadingActivity.TYPE)
                String type,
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
        implements ActivityStudentView {

    public ReadingActivityStudentView {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
    }
}
