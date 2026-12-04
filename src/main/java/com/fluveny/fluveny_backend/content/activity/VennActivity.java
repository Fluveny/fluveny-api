package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Diagrama de Venn completo ({@code activities/venn.schema.json}, FR-20, história 3.11): o aluno
 * põe cada item numa das três áreas ({@link VennArea}) ou o deixa no banco. Cada item tem o gosto
 * de Alex e a justificativa, que são {@code x-fluveny-secret}; o gosto do aluno vem do Swipe
 * ({@code {likes.<swipeItemKey>}}).
 */
@JsonTypeName(VennActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "VennActivity")
public record VennActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        ContentText prompt,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "Os itens do banco, na ordem do conteúdo (e do resultado).")
                List<VennItem> items,
        @Schema(requiredMode = RequiredMode.REQUIRED) Integer xp)
        implements Activity {

    public VennActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(xp, "xp");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "venn";
}
