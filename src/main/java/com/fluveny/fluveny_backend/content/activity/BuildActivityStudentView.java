package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Visão do aluno do Build a Sentence: a {@link BuildActivity} sem as formas aceitas nem a
 * justificativa. Os blocos vêm na ordem do conteúdo; o App embaralha.
 */
@JsonTypeName(BuildActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "BuildActivityStudentView")
public record BuildActivityStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = BuildActivity.TYPE)
                String type,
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
                        description =
                                "Quantos blocos sobram na resposta certa (o App avisa \"Heads up:"
                                        + " two words are left over.\").")
                Integer leftOver,
        @Schema(requiredMode = RequiredMode.REQUIRED) Integer xp)
        implements ActivityStudentView {

    public BuildActivityStudentView {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(leftOver, "leftOver");
        Objects.requireNonNull(xp, "xp");
    }
}
