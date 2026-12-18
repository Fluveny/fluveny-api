package com.fluveny.fluveny_backend.content.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitVersionApprovals;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Publicação de Versões de Unidade (AD-4, história 1.7) e a promoção da versão aprovada da
 * homologação para a produção (história 8.9). Só os jobs do GitHub Actions chamam, com o token de
 * deploy do ambiente ({@code Role.DEPLOY}).
 *
 * <p>Desde a virada (história 8.10), a publicação do pacote do repositório ({@code POST} sem
 * aprovação) só vale nos perfis {@code local} ou {@code test}, sem {@code prod}; fora deles o
 * {@link BundlePublishGate} responde {@code 404 BUNDLE_PUBLISH_DISABLED} depois da autenticação e
 * do papel e antes de ler o corpo, e o conteúdo só chega pelo rascunho (gerar, aprovar, publicar) e
 * pela promoção. A rota fica no contrato (AD-11: só mudança aditiva no {@code /api/v1}).
 */
@RestController
@Tag(name = "content-admin")
@RequiresRole(Role.DEPLOY)
@RequestMapping("/api/v1/admin/content/units/{unitKey}/versions")
class AdminUnitVersionController {

    private final PublishUnitVersion publisher;

    private final UnitVersionApprovals approvals;

    AdminUnitVersionController(PublishUnitVersion publisher, UnitVersionApprovals approvals) {
        this.publisher = publisher;
        this.approvals = approvals;
    }

    @Operation(
            operationId = "exportUnitVersion",
            description =
                    "A versão aprovada para a promoção (lida na homologação pelo job"
                            + " promote-content.yml): o JSON canônico, o id (sha256) e o registro"
                            + " de aprovação. Sem aprovação: 409 VERSION_NOT_APPROVED. Versão"
                            + " inexistente ou de outra Unidade: 404 UNIT_VERSION_NOT_FOUND.")
    @GetMapping("/{versionId}/export")
    ApiResponse<UnitVersionApprovals.Export> export(
            @PathVariable String unitKey, @PathVariable String versionId) {
        return ApiResponse.of(this.approvals.export(unitKey, versionId));
    }

    @Operation(
            operationId = "importUnitVersion",
            description =
                    "Recebe a versão aprovada da homologação (escrita na produção pelo job"
                            + " promote-content.yml) e responde 204: confere que o sha256 do"
                            + " canonicalJson é o versionId (senão 422 VERSION_HASH_MISMATCH),"
                            + " exige approval com approvedBy.id, approvedBy.name e approvedAt"
                            + " até 5 minutos no futuro (senão 422 VERSION_NOT_APPROVED), valida"
                            + " como a publicação (422 INVALID_CONTENT, UNIT_KEY_MISMATCH ou"
                            + " UNSUPPORTED_ACTIVITY_TYPE), grava a versão com a cópia da"
                            + " aprovação (ou reaproveita a do mesmo hash) e move o ponteiro."
                            + " Em qualquer recusa, nada é gravado. Não é atômico: uma falha"
                            + " depois da gravação pode deixar a versão aprovada gravada sem o"
                            + " ponteiro movido; rodar de novo converge. O mesmo hash noutra"
                            + " Unidade: 404 UNIT_VERSION_NOT_FOUND; versão já gravada com"
                            + " aprovação ilegível: 409 VERSION_NOT_APPROVED. Campo desconhecido:"
                            + " 400 VALIDATION_FAILED.")
    @PostMapping("/import")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void importVersion(@PathVariable String unitKey, @Valid @RequestBody ImportRequest body) {
        this.approvals.importApproved(
                unitKey, body.canonicalJson(), body.versionId(), body.approval());
    }

    /**
     * A versão aprovada que chega da homologação, como sai do {@code export}.
     *
     * @param approval nulo é recusado com {@code 422 VERSION_NOT_APPROVED}
     */
    @Schema(
            name = "UnitVersionImport",
            additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    record ImportRequest(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull String canonicalJson,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED, nullable = true)
                    VersionApproval approval) {

        /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
        @JsonAnySetter
        void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Campo desconhecido.");
        }
    }

    /**
     * {@code 201} quando a versão é nova, {@code 200} quando ela já existia (nada novo é gravado).
     * Com {@code publish=false} a versão é gravada e o ponteiro não se move.
     */
    @Operation(
            operationId = "publishUnitVersion",
            description =
                    "Publicação do pacote do repositório (história 1.7). Desde a virada (história"
                            + " 8.10), só nos perfis local ou test, sem prod: em homologação e produção,"
                            + " 404 BUNDLE_PUBLISH_DISABLED depois da autenticação e do papel e"
                            + " antes de ler o corpo e os parâmetros. O"
                            + " conteúdo chega pelo rascunho (gerar, aprovar, publicar) e pela"
                            + " promoção (export e import).",
            requestBody =
                    @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = true,
                            content =
                                    @Content(
                                            schema =
                                                    @Schema(
                                                            implementation =
                                                                    BundleDocs.UnitBundle.class))),
            responses = {
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "200",
                        description = "A versão já existia",
                        content =
                                @Content(schema = @Schema(implementation = PublicationBody.class))),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "201",
                        description = "Versão nova gravada",
                        content =
                                @Content(schema = @Schema(implementation = PublicationBody.class))),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "404",
                        description =
                                "BUNDLE_PUBLISH_DISABLED (problem+json): fora dos perfis local"
                                        + " e test, isto é, em homologação e produção",
                        content = @Content(mediaType = "application/problem+json"))
            })
    @PostMapping
    ResponseEntity<ApiResponse<Publication>> publish(
            @PathVariable String unitKey,
            @RequestParam(defaultValue = "true") boolean publish,
            @RequestBody JsonNode bundle) {
        PublishUnitVersion.Result result =
                this.publisher.publish(unitKey, bundle, publish, TypeCheck.ENFORCE);
        Publication body =
                new Publication(result.versionId(), result.created(), result.published());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.of(body));
    }

    /** Metadados da versão (o registro de hashes da homologação, Decisão 3); {@code 404} se não. */
    @Operation(operationId = "getUnitVersion")
    @GetMapping("/{versionId}")
    ApiResponse<Version> version(@PathVariable String unitKey, @PathVariable String versionId) {
        return this.publisher
                .version(unitKey, versionId)
                .map(info ->
                        ApiResponse.of(
                                new Version(
                                        info.versionId(),
                                        info.unitKey(),
                                        info.schemaVersion(),
                                        info.order(),
                                        info.createdAt(),
                                        info.published())))
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                "UNIT_VERSION_NOT_FOUND",
                                "A versão não existe nesta Unidade."));
    }

    @Schema(name = "UnitVersionPublication")
    record Publication(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean created,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean published) {}

    /** O envelope da publicação, só para o OpenAPI (o {@code ResponseEntity} esconde o tipo). */
    @Schema(name = "ApiResponseUnitVersionPublication")
    record PublicationBody(
            @Schema(requiredMode = RequiredMode.REQUIRED) Publication data, String message) {}

    @Schema(name = "UnitVersionInfo")
    record Version(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) int schemaVersion,
            @Schema(requiredMode = RequiredMode.REQUIRED) int order,
            @Schema(requiredMode = RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean published) {}
}
