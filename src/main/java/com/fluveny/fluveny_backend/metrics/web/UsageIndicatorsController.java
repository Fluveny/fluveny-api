package com.fluveny.fluveny_backend.metrics.web;

import com.fluveny.fluveny_backend.metrics.UsageIndicators;
import com.fluveny.fluveny_backend.metrics.UsagePeriod;
import com.fluveny.fluveny_backend.metrics.UsageReports;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Indicadores de uso (história 5.1, FR-33, FR-34, AD-14, UX-DR155): só o Administrador vê e exporta
 * os números de um período, calculados só de {@code events}.
 */
@RestController
@Tag(name = "metrics")
@RequiresRole(Role.ADMIN)
@RequestMapping("/api/v1/metrics/usage")
class UsageIndicatorsController {

    static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private static final String PERIOD =
            " O período são dias de America/Sao_Paulo, from e to inclusivos (AAAA-MM-DD): from"
                    + " depois de to, to depois de hoje, mais de 366 dias ou data inválida: 400"
                    + " VALIDATION_FAILED. Só ADMIN: sem sessão, 401; outro papel, 403.";

    private final UsageReports reports;

    UsageIndicatorsController(UsageReports reports) {
        this.reports = reports;
    }

    @Operation(
            operationId = "getUsageIndicators",
            description =
                    "Os indicadores de uso do período, só de events: cadastros, Visitantes,"
                            + " Progresso, Fala, pesquisa e as métricas de sucesso SM-1 a SM-6."
                            + " Alunos ativos olham os 7 dias até o fim do período; SM-1 e SM-4"
                            + " olham os eventos até 30 e 7 dias depois de cada cadastro."
                            + " Porcentagens e médias com uma casa, nulas com denominador zero."
                            + " Sem eventos, contagens zero e porcentagens e médias nulas."
                            + PERIOD)
    @GetMapping
    ApiResponse<UsageIndicators> get(
            @Parameter(description = "O primeiro dia (AAAA-MM-DD).")
                    @RequestParam
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @Parameter(description = "O último dia, inclusivo (AAAA-MM-DD).")
                    @RequestParam
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to) {
        return ApiResponse.of(this.reports.indicators(this.reports.period(from, to)));
    }

    @Operation(
            operationId = "exportUsageIndicators",
            description =
                    "A planilha CSV dos indicadores de uso do período (UTF-8 com BOM, separador ;,"
                            + " vírgula decimal): uma linha com o período e linhas indicador;valor"
                            + " com os rótulos da tela, mais a distribuição das notas da pesquisa."
                            + " Sem e-mail, nome nem identificador."
                            + PERIOD,
            responses =
                    @io.swagger.v3.oas.annotations.responses.ApiResponse(
                            responseCode = "200",
                            description = "A planilha, como anexo.",
                            content =
                                    @Content(
                                            mediaType = "text/csv",
                                            schema = @Schema(type = "string"))))
    @GetMapping("/export")
    ResponseEntity<byte[]> export(
            @Parameter(description = "O primeiro dia (AAAA-MM-DD).")
                    @RequestParam
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @Parameter(description = "O último dia, inclusivo (AAAA-MM-DD).")
                    @RequestParam
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to) {
        UsagePeriod period = this.reports.period(from, to);
        byte[] body = this.reports.csv(this.reports.indicators(period));
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(UsageReports.filename(period))
                                .build()
                                .toString())
                .body(body);
    }
}
