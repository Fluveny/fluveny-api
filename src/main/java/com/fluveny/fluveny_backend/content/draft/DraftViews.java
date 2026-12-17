package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * O que as rotas do rascunho devolvem (história 8.1). O conteúdo vai como JSON cru, com os campos
 * {@code x-fluveny-secret} (rota da equipe): o rascunho aceita conteúdo incompleto, e o formato é o
 * do JSON Schema de {@code content/schema/}, não um tipo do contrato.
 */
public final class DraftViews {

    private DraftViews() {}

    @Schema(name = "UnitDraftSummary")
    public record Summary(
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description = "O unit.json do rascunho (stages como lista de chaves).")
                    JsonNode unit,
            @Schema(requiredMode = RequiredMode.REQUIRED) long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) String updatedBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant updatedAt) {}

    @Schema(name = "UnitDraft")
    public record Draft(
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description = "O unit.json do rascunho (stages como lista de chaves).")
                    JsonNode unit,
            @Schema(requiredMode = RequiredMode.REQUIRED) long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) String updatedBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant updatedAt,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "Os Estágios na ordem de unit.stages.")
                    List<StageDraft> stages,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description =
                                    "As entradas do catálogo de mídia que o rascunho referencia,"
                                            + " como no pacote de publicação.")
                    JsonNode media,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As pendências de validação do rascunho remontado; vazia"
                                            + " quando ele pode virar versão.")
                    List<ContentProblem> problems) {}

    @Schema(name = "StageDraft")
    public record StageDraft(
            @Schema(requiredMode = RequiredMode.REQUIRED) String stageKey,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description =
                                    "O Estágio sem as Atividades (activities como lista de"
                                            + " chaves).")
                    JsonNode stage,
            @Schema(requiredMode = RequiredMode.REQUIRED) long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) String updatedBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant updatedAt,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As Atividades na ordem de stage.activities.")
                    List<ActivityDraft> activities) {}

    @Schema(name = "ActivityDraft")
    public record ActivityDraft(
            @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) String type,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description = "A Atividade inteira, com os campos x-fluveny-secret.")
                    JsonNode activity,
            @Schema(requiredMode = RequiredMode.REQUIRED) long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) String updatedBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant updatedAt) {}

    @Schema(name = "ActivityDraftSaved")
    public record ActivitySaved(
            @Schema(requiredMode = RequiredMode.REQUIRED) ActivityDraft activity,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois da gravação.")
                    List<ContentProblem> problems) {}
}
