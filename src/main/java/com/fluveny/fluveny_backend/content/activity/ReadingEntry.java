package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/** Verbete da Leitura em forma de dicionário (história 3.3): termo, significado e exemplos. */
@Schema(name = "ReadingEntry")
public record ReadingEntry(
        @Schema(requiredMode = RequiredMode.REQUIRED) String entryKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText term,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText meaning,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 4,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<ContentText> examples) {

    public ReadingEntry {
        Objects.requireNonNull(entryKey, "entryKey");
        Objects.requireNonNull(term, "term");
        Objects.requireNonNull(meaning, "meaning");
        Objects.requireNonNull(examples, "examples");
    }
}
