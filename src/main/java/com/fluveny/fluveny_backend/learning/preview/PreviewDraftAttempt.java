package com.fluveny.fluveny_backend.learning.preview;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fluveny.fluveny_backend.content.activity.Answer;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Uma resposta na prévia do rascunho (história 8.8, AD-7, AD-8): a mesma da {@link PreviewAttempt},
 * mais a revisão do rascunho que a prévia mostrou. Nada é gravado. Corpo fechado: campo
 * desconhecido dá {@code 400}.
 *
 * @param draftRevision a {@code draftRevision} da prévia aberta; outra que não a atual dá {@code
 *     409 DRAFT_CONFLICT}
 * @param activityRevision a {@code draftRevision} da Atividade na prévia aberta; outra que não a
 *     atual dá {@code 409 DRAFT_CONFLICT}
 * @param vars valores por placeholder, sem as chaves ({@code name}, {@code country}, {@code
 *     avatar.hair}, {@code likes.coffee}); ausente vale vazio
 * @param pronounSet o Conjunto de pronomes; ausente vale {@code THEY}
 */
@Schema(name = "PreviewDraftAttempt", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record PreviewDraftAttempt(
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = PreviewAttempt.KEY_PATTERN,
                        maxLength = PreviewAttempt.KEY_MAX)
                @NotNull
                @Size(max = PreviewAttempt.KEY_MAX)
                @Pattern(regexp = PreviewAttempt.KEY_PATTERN)
                String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull @Valid Answer answer,
        @Schema(
                        description = PreviewAttempt.VARS_DESCRIPTION,
                        maxProperties = PreviewAttempt.MAX_VARS)
                @Size(max = PreviewAttempt.MAX_VARS)
                Map<
                                @NotNull @Size(max = PreviewAttempt.VAR_KEY_MAX)
                                @Pattern(regexp = PreviewAttempt.VAR_KEY_PATTERN) String,
                                @NotNull @Size(max = PreviewAttempt.VAR_VALUE_MAX) String>
                        vars,
        @Schema(description = "O Conjunto de pronomes de exemplo; ausente vale THEY.")
                PronounSet pronounSet,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "A draftRevision da prévia do rascunho que foi aberta.")
                @NotNull
                Long draftRevision,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "A draftRevision da Atividade (activities[].draftRevision) na"
                                        + " prévia que foi aberta.")
                @NotNull
                Long activityRevision) {

    public PreviewDraftAttempt {
        vars = (vars == null) ? Map.of() : vars;
    }

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Sem as Variáveis (nomes de exemplo). */
    @Override
    public String toString() {
        return "PreviewDraftAttempt[activityKey="
                + this.activityKey
                + ", draftRevision="
                + this.draftRevision
                + ", activityRevision="
                + this.activityRevision
                + ", pronounSet="
                + this.pronounSet
                + ", vars=***]";
    }
}
