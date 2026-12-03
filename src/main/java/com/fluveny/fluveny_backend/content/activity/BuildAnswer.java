package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Answer do Build a Sentence ({@code $defs.answer} de {@code build.schema.json}, história 3.5): os
 * {@code blockKey} da frase montada, na ordem. No {@code expected}, uma montagem da primeira forma
 * aceita, na variante do pronome do aluno.
 */
@JsonTypeName(BuildActivity.TYPE)
@Schema(name = "BuildAnswer")
public record BuildAnswer(
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = BuildActivity.TYPE)
                String type,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 12,
                        arraySchema =
                                @Schema(
                                        requiredMode = RequiredMode.REQUIRED,
                                        description =
                                                "Os blockKey da frase, na ordem. Bloco"
                                                        + " desconhecido ou repetido e lista vazia"
                                                        + " são 400 INVALID_ANSWER."))
                List<String> blocks)
        implements Answer {

    public BuildAnswer {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(blocks, "blocks");
    }
}
