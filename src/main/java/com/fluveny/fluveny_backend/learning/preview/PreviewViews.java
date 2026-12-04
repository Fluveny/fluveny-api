package com.fluveny.fluveny_backend.learning.preview;

import com.fluveny.fluveny_backend.content.UnitVersions;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.List;

/** As respostas das rotas da prévia da equipe (história 4.4, FR-30). */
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
                    List<UnitVersions.UsefulExpression> usefulExpressions) {}
}
