package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/** Visão do aluno do Avatar: igual à {@link AvatarActivity}, que não tem segredo. */
@JsonTypeName(AvatarActivity.TYPE)
@Schema(name = "AvatarActivityStudentView")
public record AvatarActivityStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = AvatarActivity.TYPE)
                String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 4,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<AvatarFeature> features,
        @Schema(requiredMode = RequiredMode.REQUIRED) AvatarParagraph paragraph)
        implements ActivityStudentView {

    public AvatarActivityStudentView {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(paragraph, "paragraph");
    }
}
