package com.fluveny.fluveny_backend.learning.preview;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.content.DraftPreviews;
import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.UnitVersions;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** As respostas das rotas da prévia da equipe (histórias 4.4 e 8.8, FR-30). */
public final class PreviewViews {

    private PreviewViews() {}

    /**
     * Uma Unidade com as Versões que a equipe pode ver.
     *
     * @param order e {@code title} são os da versão publicada, se a lista a tem; senão, os da mais
     *     recente
     * @param versions da mais recente para a mais antiga
     */
    @Schema(name = "PreviewUnit")
    public record Unit(
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) int order,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<VersionSummary> versions) {}

    /**
     * Uma Versão de Unidade na lista.
     *
     * @param versionId o hash, {@code sha256:<hex>}
     * @param published se é a versão do ponteiro {@code published} neste ambiente
     */
    @Schema(name = "PreviewVersionSummary")
    public record VersionSummary(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean published) {}

    /**
     * A Versão de Unidade completa, com os campos {@code x-fluveny-secret} (respostas aceitas,
     * justificativas, resposta-modelo).
     *
     * @param stages na ordem do conteúdo
     */
    @Schema(name = "PreviewVersion")
    public record Version(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) int order,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean published,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<UnitVersions.Stage> stages,
            @Schema(requiredMode = RequiredMode.REQUIRED)
                    List<UnitVersions.UsefulExpression> usefulExpressions,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = MEDIA)
                    Map<String, RemoteMedia> media) {}

    private static final String MEDIA =
            "As imagens enviadas pelo Painel (source remote) que a Unidade usa, por mediaKey, só"
                    + " com a URL, como na visão do aluno (história 8.6); as bundled não aparecem.";

    /**
     * O rascunho atual da Unidade na prévia (história 8.8): a mesma forma da {@link Version}, com a
     * revisão do rascunho e as pendências. Nada aqui é versão: {@code versionId} é sempre nulo.
     *
     * @param createdAt o mesmo {@code updatedAt}, para a forma da {@link Version}
     * @param updatedAt a gravação mais recente de qualquer parte do rascunho
     */
    @Schema(name = "PreviewDraft")
    public record Draft(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            nullable = true,
                            description = "Sempre null: o rascunho não é uma versão gravada.")
                    String versionId,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "A revisão da parte Unidade do rascunho; vai na Tentativa"
                                            + " de prévia do rascunho.")
                    long draftRevision,
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) int order,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "O mesmo valor de updatedAt (a última gravação do"
                                            + " rascunho), só para manter a forma da"
                                            + " PreviewVersion: o rascunho não tem data de"
                                            + " criação.")
                    Instant createdAt,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "A gravação mais recente de qualquer parte do rascunho"
                                            + " (Unidade, Estágio ou Atividade).")
                    Instant updatedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = "Sempre false.")
                    boolean published,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "Na ordem de unit.stages; Estágio vazio vem vazio.")
                    List<DraftStage> stages,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As Expressões Úteis no formato; as fora dele ficam de fora,"
                                            + " com pendência em unitProblems.")
                    List<UnitVersions.UsefulExpression> usefulExpressions,
            @Schema(requiredMode = RequiredMode.REQUIRED, description = MEDIA)
                    Map<String, RemoteMedia> media,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As pendências do rascunho fora de Atividade (Unidade,"
                                            + " Estágio, mídia).")
                    List<DraftPreviews.Problem> unitProblems) {}

    /**
     * Um Estágio do rascunho na prévia.
     *
     * @param activities o JSON de cada Atividade como está no rascunho, mais {@code problems}
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "PreviewDraftStage")
    public record DraftStage(
            @Schema(requiredMode = RequiredMode.REQUIRED) String stageKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
            @Schema(requiredMode = RequiredMode.REQUIRED)
                    @ArraySchema(schema = @Schema(implementation = DraftActivityShape.class))
                    List<JsonNode> activities,
            ContentText completion) {}

    /**
     * Só documentação: a forma de cada Atividade do {@link DraftStage} no contrato. O objeto é a
     * Atividade como está no rascunho, com todos os campos (inclusive os {@code x-fluveny-secret}),
     * mais {@code draftRevision} e {@code problems}.
     */
    @Schema(
            name = "PreviewDraftActivity",
            additionalProperties = Schema.AdditionalPropertiesValue.TRUE,
            description =
                    "A Atividade do rascunho como está gravada, com todos os campos (inclusive"
                            + " respostas aceitas e justificativas), mais draftRevision e problems. Com problems"
                            + " vazio, o objeto tem o formato de Activity do tipo dele; com"
                            + " pendência, é o JSON cru que der (pode faltar campo obrigatório)"
                            + " e a Tentativa responde 422 PREVIEW_ACTIVITY_HAS_PROBLEMS.")
    public record DraftActivityShape(
            String activityKey,
            String type,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "A revisão da parte Atividade no rascunho; vai como"
                                            + " activityRevision na Tentativa de prévia do"
                                            + " rascunho.")
                    long draftRevision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "As pendências desta Atividade, no formato das do rascunho;"
                                            + " vazia quando ela pode ser respondida.")
                    List<DraftPreviews.Problem> problems) {}
}
