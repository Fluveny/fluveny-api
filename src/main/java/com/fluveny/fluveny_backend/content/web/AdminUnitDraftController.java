package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Importação do pacote do repositório como rascunho (história 8.1). Só o job "Importar rascunho"
 * chama, uma vez, com o token de deploy de homologação ({@code Role.DEPLOY}). Só liga com {@code
 * FLUVENY_CONTENT_DRAFTS=true}.
 */
@RestController
@Tag(name = "content-admin")
@RequiresRole(Role.DEPLOY)
@RequestMapping("/api/v1/admin/content/units/{unitKey}/draft")
class AdminUnitDraftController {

    private final UnitDrafts drafts;

    AdminUnitDraftController(UnitDrafts drafts) {
        this.drafts = drafts;
    }

    /**
     * {@code 201} quando o rascunho é gravado agora, {@code 200} quando ele já existia (nada muda,
     * nem Atividade editada).
     */
    @Operation(
            operationId = "importUnitDraft",
            description =
                    "Grava o pacote {unit, stages, media} como rascunho da Unidade, só se ela ainda"
                            + " não tem um: 201 com created true; com rascunho, 200 com created"
                            + " false, sem validar o pacote, e nada muda. Sem rascunho, valida"
                            + " com as regras da publicação: 422"
                            + " INVALID_CONTENT (com errors) ou UNIT_KEY_MISMATCH, e nada é"
                            + " gravado. Com o editor desligado (produção), 404 DRAFTS_DISABLED depois"
                            + " da autenticação.",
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
                        description = "O rascunho já existia; nada mudou",
                        content = @Content(schema = @Schema(implementation = ImportBody.class))),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(
                        responseCode = "201",
                        description = "Rascunho gravado",
                        content = @Content(schema = @Schema(implementation = ImportBody.class)))
            })
    @PostMapping
    ResponseEntity<ApiResponse<Import>> importDraft(
            @PathVariable String unitKey, @RequestBody JsonNode bundle) {
        UnitDrafts.ImportResult result = this.drafts.importBundle(unitKey, bundle);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.of(new Import(result.created())));
    }

    @Schema(name = "UnitDraftImport")
    record Import(@Schema(requiredMode = RequiredMode.REQUIRED) boolean created) {}

    /** O envelope da importação, só para o OpenAPI (o {@code ResponseEntity} esconde o tipo). */
    @Schema(name = "ApiResponseUnitDraftImport")
    record ImportBody(@Schema(requiredMode = RequiredMode.REQUIRED) Import data, String message) {}
}
