package com.fluveny.fluveny_backend.learning.student;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.content.RemoteMedia;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.Map;

/**
 * O resumo da Unidade concluída (história 3.9, FR-12, UX-DR49): a tela de conclusão com o Badge.
 *
 * @param versionId a versão publicada quando a Unidade foi concluída
 * @param completedAt quando a Unidade foi concluída
 * @param xpAwarded a soma do XP das Atividades da versão publicada
 * @param averageResultPct a média arredondada das Atividades corrigidas; ausente sem nenhuma
 * @param skippedCount as Atividades puladas, gravadas na conclusão
 * @param studyTimeMs a soma dos tempos gravados, em milissegundos
 * @param badge o Badge da conclusão; ausente se ele ainda não foi gravado
 * @param media a arte do Badge, se foi enviada pelo Painel ({@code source: remote}, história 8.6),
 *     por {@code mediaKey}; vazio sem ela
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "StudentUnitSummary")
public record StudentUnitSummary(
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
        @Schema(requiredMode = RequiredMode.REQUIRED) Instant completedAt,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "0") long xpAwarded,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        minimum = "0",
                        maximum = "100",
                        description =
                                "A média arredondada das Atividades corrigidas da versão"
                                        + " publicada. Ausente sem nenhuma.")
                Integer averageResultPct,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        minimum = "0",
                        description =
                                "As Atividades puladas da Unidade, contadas na conclusão (as mesmas"
                                        + " do Badge).")
                int skippedCount,
        @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "0") long studyTimeMs,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        description =
                                "O Badge da conclusão da Unidade. Ausente se a gravação dele"
                                        + " falhou; a próxima leitura tenta de novo.")
                StudentBadge badge,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "A arte do Badge, se foi enviada pelo Painel (source remote), por"
                                        + " mediaKey, com a URL; vazio se ela vem no App.")
                Map<String, RemoteMedia> media) {}
