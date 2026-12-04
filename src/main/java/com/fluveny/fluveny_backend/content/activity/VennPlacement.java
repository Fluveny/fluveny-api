package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Um item posto numa área do Diagrama de Venn (história 3.11). A área chega como texto e o corretor
 * a confere ({@link VennArea#of}): fora do {@code enum} é {@code 400 INVALID_ANSWER}, não erro de
 * leitura do corpo.
 */
@Schema(name = "VennPlacement")
public record VennPlacement(
        @Schema(requiredMode = RequiredMode.REQUIRED) String itemKey,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        allowableValues = {
                            VennArea.STUDENT_VALUE,
                            VennArea.BOTH_VALUE,
                            VennArea.ALEX_VALUE
                        },
                        description = "student (I like), both (Both) ou alex (Alex likes).")
                String area) {

    public VennPlacement {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(area, "area");
    }
}
