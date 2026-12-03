package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Build a Sentence completo ({@code activities/build.schema.json}, FR-20, história 3.5): o aluno
 * monta a frase tocando os blocos do banco. Tem as formas aceitas e a justificativa, que são {@code
 * x-fluveny-secret}. Toda forma aceita é montável com blocos distintos, usando exatamente {@code
 * blocks − leftOver} blocos ({@code ContentValidator}).
 */
@JsonTypeName(BuildActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "BuildActivity")
public record BuildActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        ContentText prompt,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "Os blocos do banco, na ordem do conteúdo, com os que sobram: o App"
                                        + " embaralha.")
                List<BuildBlock> blocks,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "Quantos blocos sobram na resposta certa.")
                Integer leftOver,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "As formas aceitas da frase; a primeira vai no expected.")
                List<ContentText> accepted,
        ContentText justification,
        @Schema(requiredMode = RequiredMode.REQUIRED) Integer xp)
        implements Activity {

    public BuildActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(leftOver, "leftOver");
        Objects.requireNonNull(accepted, "accepted");
        Objects.requireNonNull(xp, "xp");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "build";
}
