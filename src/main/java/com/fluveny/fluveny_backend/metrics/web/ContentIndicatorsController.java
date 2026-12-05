package com.fluveny.fluveny_backend.metrics.web;

import com.fluveny.fluveny_backend.metrics.ContentIndicators;
import com.fluveny.fluveny_backend.metrics.ContentReports;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Indicadores de conteúdo (história 5.2, FR-31, AD-14, UX-DR154): o Criador de Conteúdo e o
 * Administrador veem, por Atividade de uma Unidade, onde os Alunos erram, abandonam e pedem ajuda,
 * calculado só de {@code events}.
 */
@RestController
@Tag(name = "metrics")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/metrics/content")
class ContentIndicatorsController {

    private final ContentReports reports;

    ContentIndicatorsController(ContentReports reports) {
        this.reports = reports;
    }

    @Operation(
            operationId = "getContentIndicators",
            description =
                    "Os indicadores de conteúdo da Unidade, só de events e sem período: uma linha"
                            + " por activityKey com ACTIVITY_STARTED ou ACTIVITY_COMPLETED na"
                            + " Unidade, de qualquer versão (inclusive Atividades que saíram da"
                            + " publicada), só com eventos de Alunos. Iniciaram (Alunos"
                            + " distintos), primeiras conclusões, Resultado médio e Erro na 1ª"
                            + " tentativa (das primeiras GRADED), abandono (dos que iniciaram, os"
                            + " cuja última Atividade iniciada é esta há 7 dias ou mais, sem"
                            + " concluí-la depois), Extra Help e, só na Fala, \"Não posso falar"
                            + " agora\" (das primeiras). Porcentagens e médias com uma casa, nulas"
                            + " com denominador zero. Unidade sem eventos: lista vazia. unitKey"
                            + " ausente ou vazio: 400 VALIDATION_FAILED. CONTENT_CREATOR ou ADMIN:"
                            + " sem sessão, 401; STUDENT, 403.")
    @GetMapping
    ApiResponse<ContentIndicators> get(
            @Parameter(description = "A Unidade (unitKey).") @RequestParam String unitKey) {
        return ApiResponse.of(this.reports.indicators(unitKey));
    }
}
