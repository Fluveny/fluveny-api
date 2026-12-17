package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.content.draft.DraftViews;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * O rascunho de Unidade do editor de conteúdo (AD-4, história 8.1): só a equipe, Criador de
 * Conteúdo e Administrador (que herda). As respostas trazem os campos {@code x-fluveny-secret}, por
 * isso a rota fica em {@code /api/v1/admin/}. Só liga com {@code FLUVENY_CONTENT_DRAFTS=true}.
 */
@RestController
@Tag(name = "content-drafts")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/admin/content/drafts")
class DraftController {

    /** O que vale para toda rota. */
    private static final String ACCESS =
            " Só CONTENT_CREATOR e ADMIN: sem sessão, 401; Aluno, 403. Com o editor desligado"
                    + " (produção), 404 DRAFTS_DISABLED.";

    private final UnitDrafts drafts;

    DraftController(UnitDrafts drafts) {
        this.drafts = drafts;
    }

    @Operation(
            operationId = "listUnitDrafts",
            description =
                    "As Unidades com rascunho, pela order, cada uma com o unit.json e a revisão."
                            + ACCESS)
    @GetMapping
    ApiResponse<List<DraftViews.Summary>> list() {
        return ApiResponse.of(this.drafts.list());
    }

    @Operation(
            operationId = "getUnitDraft",
            description =
                    "O rascunho inteiro: a Unidade, os Estágios na ordem de unit.stages e as"
                            + " Atividades na ordem de cada Estágio, cada parte com revision,"
                            + " updatedBy e updatedAt; a mídia referenciada; e as pendências de"
                            + " validação (problems), as mesmas da publicação. Unidade sem"
                            + " rascunho: 404 DRAFT_NOT_FOUND. Chave fora do formato: 400"
                            + " INVALID_ID."
                            + ACCESS)
    @GetMapping("/{unitKey}")
    ApiResponse<DraftViews.Draft> draft(@PathVariable String unitKey) {
        return ApiResponse.of(this.drafts.draft(unitKey));
    }

    @Operation(
            operationId = "saveActivityDraft",
            description =
                    "Grava a Atividade se revision é a gravada; a revisão sobe 1 e o autor é o da"
                            + " sessão. Conteúdo incompleto é gravado, e problems traz as"
                            + " pendências do rascunho inteiro. Nada é publicado. Revisão velha:"
                            + " 409 DRAFT_CONFLICT, com a Atividade atual em current. activityKey"
                            + " diferente do caminho: 422 ACTIVITY_KEY_MISMATCH; type diferente"
                            + " do gravado: 422 ACTIVITY_TYPE_CHANGED. Atividade inexistente: 404"
                            + " ACTIVITY_NOT_FOUND; Unidade sem rascunho: 404 DRAFT_NOT_FOUND."
                            + " Corpo fora do formato: 400 VALIDATION_FAILED. Com a sessão do"
                            + " navegador (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @PutMapping("/{unitKey}/activities/{activityKey}")
    ApiResponse<DraftViews.ActivitySaved> saveActivity(
            @PathVariable String unitKey,
            @PathVariable String activityKey,
            @Valid @RequestBody ActivityWrite body) {
        return ApiResponse.of(
                this.drafts.saveActivity(unitKey, activityKey, body.revision(), body.activity()));
    }

    /**
     * @param revision a revisão lida da Atividade
     * @param activity a Atividade inteira, com o mesmo {@code activityKey} e {@code type}
     */
    @Schema(name = "ActivityDraftWrite")
    record ActivityWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description = "A Atividade inteira, no formato do JSON Schema.")
                    @NotNull
                    JsonNode activity) {}
}
