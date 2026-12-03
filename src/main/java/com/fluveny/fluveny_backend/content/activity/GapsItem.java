package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Item das Lacunas: uma lacuna e as respostas aceitas dela (a primeira vai no {@code expected}).
 * {@code accepted}, {@code personalized} e {@code justification} são {@code x-fluveny-secret}; a
 * justificativa é opcional. Na história 3.7, {@code personalized} traz as respostas montadas com as
 * escolhas do aluno: com alguma aplicável, valem só elas; sem nenhuma, vale o {@code accepted} (a
 * reserva).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "GapsItem")
public record GapsItem(
        @Schema(requiredMode = RequiredMode.REQUIRED) String itemKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ContentText> accepted,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 10,
                        arraySchema =
                                @Schema(
                                        description =
                                                "As respostas montadas com as escolhas do aluno;"
                                                        + " com alguma aplicável, o accepted não"
                                                        + " vale."))
                List<GapsPersonalized> personalized,
        ContentText justification) {

    public GapsItem {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(accepted, "accepted");
    }
}
