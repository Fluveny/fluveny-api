package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Swipe de preferências ({@code activities/swipe.schema.json}, FR-21, história 3.4): Tipo
 * expositivo em que o aluno marca I LIKE ou I DON'T LIKE em cada cartão e, no fim, vê o menu com as
 * frases. As escolhas são as Variáveis {@code {likes.<itemKey>}} ({@code like} ou {@code dislike}),
 * gravadas à parte ({@code PUT /students/me/swipe-choices} ou no aparelho do Visitante). Sem
 * Answer, sem segredo e sem XP. A conclusão é {@code VIEWED}.
 */
@JsonTypeName(SwipeActivity.TYPE)
@Schema(name = "SwipeActivity")
public record SwipeActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText instruction,
        @ArraySchema(
                        minItems = 2,
                        maxItems = 10,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<SwipeItem> items,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText menuTitle)
        implements Activity {

    public SwipeActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(menuTitle, "menuTitle");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "swipe";

    /** Os {@code itemKey} dos cartões. */
    public Set<String> itemKeys() {
        return this.items.stream().map(SwipeItem::itemKey).collect(Collectors.toSet());
    }
}
