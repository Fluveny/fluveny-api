package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.content.draft.DraftViews;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * O JSON Schema do conteúdo para o formulário de Atividade do Painel (AD-6, história 8.4), com as
 * anotações {@code x-fluveny-editor}. Rota da equipe, atrás da mesma flag do rascunho.
 */
@RestController
@Tag(name = "content-drafts")
@RequiresRole(Role.CONTENT_CREATOR)
class ContentSchemaController {

    private final UnitDrafts drafts;

    ContentSchemaController(UnitDrafts drafts) {
        this.drafts = drafts;
    }

    @Operation(
            operationId = "getContentSchema",
            description =
                    "Todos os arquivos .schema.json de content/schema (Tipos de Atividade, text,"
                            + " key, media, unit e stage), pelo caminho relativo, com as anotações"
                            + " x-fluveny-editor (rótulo, ordem, ajuda e widget de cada campo), e"
                            + " os Tipos que têm formulário (editorTypes) e o registro dos nomes"
                            + " de widget (widgets). Só CONTENT_CREATOR e"
                            + " ADMIN: sem sessão, 401; Aluno, 403. Com o editor desligado"
                            + " (produção), 404 DRAFTS_DISABLED.")
    @GetMapping("/api/v1/admin/content/schema")
    ApiResponse<DraftViews.EditorSchema> schema() {
        return ApiResponse.of(this.drafts.editorSchema());
    }
}
