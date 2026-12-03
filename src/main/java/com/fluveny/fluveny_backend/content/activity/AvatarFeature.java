package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Uma linha de chips do Avatar (história 3.2): a Variável que a escolha grava ({@code field}), o
 * rótulo, a frase gerada (com o próprio {@code {avatar.<field>}}) e as opções. Não tem segredo.
 */
@Schema(name = "AvatarFeature")
public record AvatarFeature(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        allowableValues = {FIELD_SKIN_TONE, FIELD_HEIGHT, FIELD_HAIR, FIELD_EYES})
                String field,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText label,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText sentence,
        @ArraySchema(
                        minItems = 2,
                        maxItems = 8,
                        schema = @Schema(requiredMode = RequiredMode.REQUIRED))
                @Schema(requiredMode = RequiredMode.REQUIRED)
                List<AvatarOption> options) {

    public static final String FIELD_SKIN_TONE = "skinTone";

    public static final String FIELD_HEIGHT = "height";

    public static final String FIELD_HAIR = "hair";

    public static final String FIELD_EYES = "eyes";

    /** Os quatro campos do avatar, na ordem do perfil (AD-8). */
    public static final List<String> FIELDS =
            List.of(FIELD_SKIN_TONE, FIELD_HEIGHT, FIELD_HAIR, FIELD_EYES);

    public AvatarFeature {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(sentence, "sentence");
        Objects.requireNonNull(options, "options");
    }

    /** Se {@code value} é o valor de uma das opções. */
    public boolean offers(String value) {
        return this.options.stream().anyMatch(option -> option.value().equals(value));
    }
}
