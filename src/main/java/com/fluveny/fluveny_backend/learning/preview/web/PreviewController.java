package com.fluveny.fluveny_backend.learning.preview.web;

import com.fluveny.fluveny_backend.learning.preview.PreviewAttempt;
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
 * A prévia de uma Versão de Unidade (história 4.4, FR-30): só a equipe, Criador de Conteúdo e
 * Administrador (que herda). As respostas trazem os campos {@code x-fluveny-secret}, por isso a
 * rota fica em {@code /api/v1/admin/}, fora das rotas do aluno (AD-6). Com o cookie, a escrita
 * exige o {@code X-Fluveny-Client}. Nada é gravado.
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
}
