package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Diálogo ({@code activities/dialogue.schema.json}, FR-13): Tipo expositivo, sem Answer, sem
 * segredo e sem XP. A conclusão é {@code VIEWED}.
 */
@JsonTypeName(DialogueActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "DialogueActivity")
public record DialogueActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @Schema(
                        description = Scene.DESCRIPTION,
                        allowableValues = {Scene.ROOM, Scene.OFFICE, Scene.CAFE, Scene.BOARD})
                String scene,
        @ArraySchema(minItems = 1, schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<DialogueLine> lines)
        implements Activity {

    public DialogueActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(lines, "lines");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "dialogue";
}
