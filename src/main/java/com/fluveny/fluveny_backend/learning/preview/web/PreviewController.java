package com.fluveny.fluveny_backend.learning.preview.web;

import com.fluveny.fluveny_backend.learning.preview.PreviewAttempt;
import com.fluveny.fluveny_backend.learning.preview.PreviewDraftAttempt;
import com.fluveny.fluveny_backend.learning.preview.PreviewViews;
import com.fluveny.fluveny_backend.learning.preview.UnitPreview;
import com.fluveny.fluveny_backend.learning.visitor.AttemptResult;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A prévia de uma Versão de Unidade (história 4.4, FR-30) e do rascunho atual (história 8.8): só a
 * equipe, Criador de Conteúdo e Administrador (que herda). As respostas trazem os campos {@code
 * x-fluveny-secret}, por isso a rota fica em {@code /api/v1/admin/}, fora das rotas do aluno
 * (AD-6). Com o cookie, a escrita exige o {@code X-Fluveny-Client}. Nada é gravado.
 */
@RestController
@Tag(name = "preview")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/admin/preview")
class PreviewController {

    /** O que vale para toda rota. */
    private static final String ACCESS =
            " Só CONTENT_CREATOR e ADMIN: sem sessão, 401; Aluno, 403; sessão de conta"
                    + " desativada, 401 ACCOUNT_DEACTIVATED.";

    private final UnitPreview preview;

    PreviewController(UnitPreview preview) {
        this.preview = preview;
    }

    @Operation(
            operationId = "listPreviewUnits",
            description =
                    "As Unidades com as Versões que a equipe pode ver, por order, cada uma com as"
                            + " versões da mais recente para a mais antiga e a publicada"
                            + " marcada (published). Com fluveny.preview.include-unpublished"
                            + " (homologação e local), todas as versões gravadas; sem ela"
                            + " (produção), só a publicada."
                            + ACCESS)
    @GetMapping("/units")
    ApiResponse<List<PreviewViews.Unit>> units() {
        return ApiResponse.of(this.preview.units());
    }

    @Operation(
            operationId = "getPreviewVersion",
            description =
                    "A Versão completa: a Unidade, os Estágios em ordem e as Atividades com todos"
                            + " os campos, inclusive respostas aceitas, justificativas e"
                            + " resposta-modelo. Versão inexistente ou fora do que a lista"
                            + " mostra: 404 UNIT_VERSION_NOT_FOUND. Id fora do formato: 400"
                            + " INVALID_ID."
                            + ACCESS)
    @GetMapping("/versions/{versionId}")
    ApiResponse<PreviewViews.Version> version(@PathVariable String versionId) {
        return ApiResponse.of(this.preview.version(versionId));
    }

    @Operation(
            operationId = "gradePreviewAttempt",
            description =
                    "Corrige a resposta pelo mesmo corretor do Aluno, com as Variáveis (vars) e o"
                            + " Conjunto de pronomes (pronounSet, padrão THEY) enviados; como na"
                            + " Tentativa do Aluno, o nome e o país vêm na resposta como tokens"
                            + " ({name}, {country}) e não vão ao corretor. Devolve"
                            + " o Resultado sempre com expected e as justificativas, e xpAwarded"
                            + " 0. Nada é gravado: sem Progresso, XP, recibo, evento, Badge nem"
                            + " conclusão. Tipo expositivo ou resposta fora do formato: 400"
                            + " INVALID_ANSWER. Atividade fora da versão: 404 NOT_FOUND. Versão"
                            + " como no GET da versão. Campo desconhecido: 400"
                            + " VALIDATION_FAILED. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client, senão 403 CLIENT_HEADER_REQUIRED."
                            + ACCESS)
    @PostMapping("/versions/{versionId}/attempts")
    ApiResponse<AttemptResult> attempt(
            @PathVariable String versionId, @Valid @RequestBody PreviewAttempt body) {
        return ApiResponse.of(this.preview.attempt(versionId, body));
    }

    /** O que vale para as rotas do rascunho. */
    private static final String DRAFT_ACCESS =
            " Só com o editor ligado (fluveny.content.drafts-enabled): desligado, 404"
                    + " DRAFTS_DISABLED. Unidade sem rascunho: 404 DRAFT_NOT_FOUND; unitKey fora"
                    + " do formato: 400 INVALID_ID.";

    @Operation(
            operationId = "getPreviewDraft",
            description =
                    "O rascunho atual da Unidade na forma da PreviewVersion (versionId null,"
                            + " published false, createdAt igual a updatedAt), com updatedAt (a"
                            + " última gravação de qualquer parte), draftRevision (a revisão da"
                            + " parte Unidade), media (as imagens remote que o rascunho usa),"
                            + " unitProblems (as pendências fora de Atividade) e, em cada"
                            + " Atividade, draftRevision (a revisão dela) e problems (as"
                            + " pendências dela; activityKey repetida tem pendência em todas as"
                            + " ocorrências). A Atividade vem como está no rascunho, com todos"
                            + " os campos; com pendência, é o JSON cru que der. Estágio vazio e"
                            + " Unidade sem Estágios vêm vazios. Nada é gravado."
                            + DRAFT_ACCESS
                            + ACCESS)
    @GetMapping("/drafts/{unitKey}")
    ApiResponse<PreviewViews.Draft> draft(@PathVariable String unitKey) {
        return ApiResponse.of(this.preview.draft(unitKey));
    }

    @Operation(
            operationId = "gradePreviewDraftAttempt",
            description =
                    "Corrige a resposta contra a Atividade do rascunho atual, com as mesmas regras"
                            + " de gradePreviewAttempt: mesmo corretor, nome e país como tokens,"
                            + " expected e justificativas sempre, xpAwarded 0 e nada gravado (nem"
                            + " no rascunho). A prévia está velha se draftRevision não é a"
                            + " revisão atual da Unidade ou activityRevision não é a da"
                            + " Atividade: 409 DRAFT_CONFLICT, o mesmo código do editor, com"
                            + " current só com a chave e a revisão atual da parte ({unitKey,"
                            + " revision} ou {activityKey, revision}), sem o conteúdo e o autor"
                            + " que o current do editor traz. Ordem: revisão da Unidade (409),"
                            + " Atividade fora do rascunho (404 NOT_FOUND), revisão da Atividade"
                            + " (409), pendência (422 PREVIEW_ACTIVITY_HAS_PROBLEMS, inclusive"
                            + " activityKey repetida). Tipo expositivo ou resposta fora do"
                            + " formato: 400 INVALID_ANSWER. Campo desconhecido: 400"
                            + " VALIDATION_FAILED. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client, senão 403 CLIENT_HEADER_REQUIRED."
                            + DRAFT_ACCESS
                            + ACCESS)
    @PostMapping("/drafts/{unitKey}/attempts")
    ApiResponse<AttemptResult> draftAttempt(
            @PathVariable String unitKey, @Valid @RequestBody PreviewDraftAttempt body) {
        return ApiResponse.of(this.preview.draftAttempt(unitKey, body));
    }
}
