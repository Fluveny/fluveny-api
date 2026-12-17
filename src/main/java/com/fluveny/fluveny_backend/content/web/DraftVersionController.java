package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.content.draft.DraftVersions;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionApprovals.VersionEntry;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * As Versões geradas do rascunho (AD-4, AD-12, história 8.9): gerar, listar, aprovar e publicar em
 * homologação. Só a equipe (CONTENT_CREATOR e ADMIN); aprovar e publicar, só quem tem a marca de
 * Aprovador de conteúdo. Só liga com {@code FLUVENY_CONTENT_DRAFTS=true}.
 */
@RestController
@Tag(name = "content-drafts")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/admin/content/drafts/{unitKey}/versions")
class DraftVersionController {

    private static final String ACCESS =
            " Só CONTENT_CREATOR e ADMIN: sem sessão, 401; Aluno, 403. Com o editor desligado"
                    + " (produção), 404 DRAFTS_DISABLED. Chave ou id fora do formato: 400"
                    + " INVALID_ID.";

    private static final String APPROVER =
            " Só conta com a marca de Aprovador de conteúdo (contentApprover em"
                    + " GET /api/v1/staff/me): sem ela, 403 CONTENT_APPROVER_REQUIRED. Versão"
                    + " inexistente ou de outra Unidade: 404 UNIT_VERSION_NOT_FOUND. Com a sessão"
                    + " do navegador (cookie), exige X-Fluveny-Client.";

    private final DraftVersions versions;

    DraftVersionController(DraftVersions versions) {
        this.versions = versions;
    }

    @Operation(
            operationId = "generateDraftVersion",
            description =
                    "Gera a versão do rascunho: monta o pacote (o mesmo da prévia e da"
                            + " publicação), roda a validação da publicação (schema, FR-29,"
                            + " sinceAppVersion ≤ minAppVersion, imagem remote) e grava a"
                            + " UnitVersion como candidata, sem publicar, com o autor da sessão."
                            + " Versão nova: 201 com created true; o mesmo conteúdo de uma versão"
                            + " existente: 200 com created false, sem mudar o autor. Com"
                            + " pendência: 422 DRAFT_HAS_PROBLEMS com a lista em problems, e nada"
                            + " é gravado. draftRevision diferente da revisão da Unidade ou"
                            + " draftToken diferente do atual (qualquer Estágio ou Atividade"
                            + " mudou depois da leitura): 409 DRAFT_CONFLICT. Unidade sem"
                            + " rascunho: 404 DRAFT_NOT_FOUND. Com a sessão do navegador"
                            + " (cookie), exige X-Fluveny-Client."
                            + ACCESS,
            responses = {
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "200",
                        description = "O mesmo conteúdo já era uma versão",
                        content = @Content(schema = @Schema(implementation = GeneratedBody.class))),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "201",
                        description = "Versão nova gravada",
                        content = @Content(schema = @Schema(implementation = GeneratedBody.class)))
            })
    @PostMapping
    ResponseEntity<ApiResponse<Generated>> generate(
            @PathVariable String unitKey, @Valid @RequestBody GenerateRequest body) {
        PublishUnitVersion.Result result =
                this.versions.generate(unitKey, body.draftRevision(), body.draftToken());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.of(new Generated(result.versionId(), result.created())));
    }

    @Operation(
            operationId = "listDraftVersions",
            description =
                    "As versões da Unidade, da mais recente para a mais antiga, com autor, data,"
                            + " aprovação e se é a publicada neste ambiente. Versões do job de"
                            + " publicação do repositório vêm com createdBy null."
                            + ACCESS)
    @GetMapping
    ApiResponse<List<VersionEntry>> list(@PathVariable String unitKey) {
        return ApiResponse.of(this.versions.list(unitKey));
    }

    @Operation(
            operationId = "approveDraftVersion",
            description =
                    "Aprova a versão: grava {approvedBy, approvedAt} uma vez, sem mudar o JSON"
                            + " canônico nem o hash. Já aprovada: 200 com a aprovação existente."
                            + APPROVER
                            + ACCESS)
    @PostMapping("/{versionId}/approve")
    ApiResponse<VersionApproval> approve(
            @PathVariable String unitKey, @PathVariable String versionId) {
        return ApiResponse.of(this.versions.approve(unitKey, versionId));
    }

    @Operation(
            operationId = "publishDraftVersion",
            description =
                    "Publica a versão aprovada neste ambiente (homologação): o aluno passa a ver"
                            + " esta versão. Responde 204. Versão sem aprovação: 409"
                            + " VERSION_NOT_APPROVED. Tipo ou imagem que o App mínimo não"
                            + " renderiza mais: 422 UNSUPPORTED_ACTIVITY_TYPE. Nos dois casos o"
                            + " ponteiro não se move. Repete a validação inteira da publicação"
                            + " (422 INVALID_CONTENT ou UNIT_KEY_MISMATCH também)."
                            + APPROVER
                            + ACCESS)
    @PostMapping("/{versionId}/publish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void publish(@PathVariable String unitKey, @PathVariable String versionId) {
        this.versions.publish(unitKey, versionId);
    }

    /**
     * @param draftRevision a revisão lida da parte Unidade do rascunho
     * @param draftToken o {@code draftToken} lido do rascunho inteiro
     */
    @Schema(name = "DraftVersionGenerate")
    record GenerateRequest(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long draftRevision,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotBlank String draftToken) {}

    @Schema(name = "DraftVersionGenerated")
    record Generated(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean created) {}

    /** O envelope da geração, só para o OpenAPI (o {@code ResponseEntity} esconde o tipo). */
    @Schema(name = "ApiResponseDraftVersionGenerated")
    record GeneratedBody(
            @Schema(requiredMode = RequiredMode.REQUIRED) Generated data, String message) {}
}
