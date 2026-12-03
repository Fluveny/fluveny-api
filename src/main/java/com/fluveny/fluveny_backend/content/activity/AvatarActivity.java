package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Avatar por listas de vocabulário ({@code activities/avatar.schema.json}, FR-21, história 3.2):
 * Tipo expositivo em que o aluno escolhe uma opção por feature e vê o parágrafo. As escolhas são as
 * Variáveis {@code {avatar.<field>}}, gravadas à parte ({@code PUT /students/me/avatar-choices} ou
 * no aparelho do Visitante). Sem Answer, sem segredo e sem XP. A conclusão é {@code VIEWED}.
 */
@JsonTypeName(AvatarActivity.TYPE)
@Schema(name = "AvatarActivity")
public record AvatarActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 4,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<AvatarFeature> features,
        @Schema(requiredMode = RequiredMode.REQUIRED) AvatarParagraph paragraph)
        implements Activity {

    public AvatarActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(paragraph, "paragraph");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "avatar";

    /** A feature do campo, se a Atividade a tem. */
    public Optional<AvatarFeature> feature(String field) {
        return this.features.stream().filter(feature -> feature.field().equals(field)).findFirst();
    }
}
