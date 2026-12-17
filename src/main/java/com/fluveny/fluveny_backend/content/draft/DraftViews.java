package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * O que as rotas do rascunho devolvem (histórias 8.1 a 8.4). O conteúdo vai como JSON cru, com os
 * campos {@code x-fluveny-secret} (rota da equipe): o rascunho aceita conteúdo incompleto, e o
 * formato é o do JSON Schema de {@code content/schema/}, não um tipo do contrato.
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
                            implementation = Object.class,
                            description =
                                    "O catálogo de mídia inteiro do rascunho (história 8.6):"
                                            + " mediaKey → {kind, source, url?, alt?}, inclusive"
                                            + " as imagens enviadas que nenhuma Atividade usa"
                                            + " ainda.")
                    JsonNode catalog,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As pendências de validação do rascunho remontado; vazia"
                                            + " quando ele pode virar versão.")
                    List<ContentProblem> problems,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "Token opaco do rascunho inteiro (história 8.9): muda quando"
                                            + " qualquer parte (Unidade, Estágio ou Atividade) é"
                                            + " gravada, criada ou removida. A geração de versão"
                                            + " exige o token lido.")
                    String draftToken) {}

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

    @Schema(name = "StageDraftSaved")
    public record StageSaved(
            @Schema(requiredMode = RequiredMode.REQUIRED) StageDraft stage,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "A revisão da Unidade depois da gravação (criar Estágio a"
                                            + " sobe).")
                    long unitRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois da gravação.")
                    List<ContentProblem> problems) {}

    @Schema(name = "StageDraftRemoved")
    public record StageRemoved(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "Quantas Atividades saíram junto com o Estágio.")
                    long removedActivities,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "A revisão da Unidade depois da remoção.")
                    long unitRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois da remoção.")
                    List<ContentProblem> problems) {}

    @Schema(name = "ActivityDraftCreated")
    public record ActivityCreated(
            @Schema(requiredMode = RequiredMode.REQUIRED) ActivityDraft activity,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "A revisão do Estágio depois da criação (criar Atividade a"
                                            + " sobe).")
                    long stageRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois da criação.")
                    List<ContentProblem> problems) {}

    @Schema(name = "ActivityDraftRemoved")
    public record ActivityRemoved(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "A revisão do Estágio depois da remoção.")
                    long stageRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois da remoção.")
                    List<ContentProblem> problems) {}

    @Schema(name = "DraftNewKey")
    public record NewKey(
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "A primeira de keys.")
                    String key,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As chaves novas, <prefix>-<sufixo>, distintas entre si e"
                                            + " fora de avoid, de toda chave do rascunho e das"
                                            + " versões da Unidade.")
                    List<String> keys) {}

    @Schema(name = "DraftMediaUploaded")
    public record MediaUploaded(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "O mediaKey novo, gerado pelo servidor.")
                    String mediaKey,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description =
                                    "O catálogo de mídia inteiro do rascunho, já com a imagem nova"
                                            + " ({kind: image, source: remote, url, alt}), como o"
                                            + " catalog do GET.")
                    JsonNode catalog,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "A revisão da Unidade depois do envio (o envio a sobe).")
                    long unitRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "As pendências do rascunho inteiro depois do envio.")
                    List<ContentProblem> problems) {}

    @Schema(name = "UnitContentDraftSaved")
    public record UnitContentSaved(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "A parte Unidade depois da gravação, com a revisão nova.")
                    Summary unit,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As pendências do rascunho inteiro depois da gravação,"
                                            + " inclusive as de schema das Expressões Úteis e dos"
                                            + " Badges.")
                    List<ContentProblem> problems) {}

    @Schema(name = "ContentEditorSchema")
    public record EditorSchema(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description =
                                    "Os arquivos do JSON Schema do conteúdo, pelo caminho relativo"
                                            + " a content/schema (activities/choice.schema.json,"
                                            + " text.schema.json…), com as anotações"
                                            + " x-fluveny-editor.")
                    JsonNode files,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "Os Tipos de Atividade que já têm formulário no Painel.")
                    List<String> editorTypes,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "O registro dos nomes de widget de x-fluveny-editor, em ordem"
                                            + " alfabética.")
                    List<String> widgets,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As propriedades do unit.schema.json com formulário no Painel"
                                            + " (usefulExpressions e badges), gravadas por PUT"
                                            + " .../drafts/{unitKey}/unit-content.")
                    List<String> unitEditor) {}
}
