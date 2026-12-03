package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/** Visão do aluno do Swipe: igual à {@link SwipeActivity}, que não tem segredo. */
@JsonTypeName(SwipeActivity.TYPE)
@Schema(name = "SwipeActivityStudentView")
public record SwipeActivityStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = SwipeActivity.TYPE)
                String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText instruction,
        @ArraySchema(
                        minItems = 2,
                        maxItems = 10,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<SwipeItem> items,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText menuTitle)
        implements ActivityStudentView {

    public SwipeActivityStudentView {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(menuTitle, "menuTitle");
    }
}
