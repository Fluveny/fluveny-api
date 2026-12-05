package com.fluveny.fluveny_backend.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.metrics.infrastructure.Event;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;

/**
 * Indicadores de uso contra o Mongo 8 (história 5.1): um conjunto de eventos de exemplo com a
 * contagem feita à mão, a fronteira de fuso de São Paulo (UTC-3), o período vazio, a validação do
 * período, a planilha sem identificador e o índice {@code type_occurredAt}.
 *
 * <p>Período de 01/11/2026 a 10/11/2026 ({@code [2026-11-01T03:00Z, 2026-11-11T03:00Z)}). Alunos:
 *
 * <ul>
 *   <li>A: cadastro do Visitante em 01/11; Fala respondida em 01/11, Fala pulada e Escolha em
 *       02/11, Estágio em 02/11, Unidade em 05/11, pesquisa (5, 4) em 05/11.
 *   <li>B: cadastro em 03/11; Fala respondida duas vezes em 03/11 (refazer), Escolha em 08/11 e em
 *       09/11 (duas na janela de ativos), Estágio em 08/11, pesquisa (3, 5) em 08/11, Unidade em
 *       20/11 (fora do período, dentro dos 30 dias).
 *   <li>C: cadastro do Visitante às 02:30Z de 11/11 (23:30 de 10/11 em SP); Escolha às 02:40Z de
 *       11/11 (10/11 em SP) e em 16/11 (fora do período, no 6º dia depois do cadastro: conta na
 *       SM-4).
 *   <li>D: cadastro em 31/10 (fora); Fala pulada às 12:00Z de 02/11 e Escolha às 01:00Z de 03/11
 *       (22:00 de 02/11 em SP: um dia só em SP, dois em UTC), Unidade em 04/11, pesquisa em 15/11
 *       (fora).
 *   <li>E: cadastro às 12:00Z de 09/11; Escolha em 11/11 e em 16/11 (o 7º dia depois do cadastro,
 *       fora da SM-4: só um dia na janela) e Unidade às 12:00:01Z de 09/12 (um segundo depois dos
 *       30 dias, fora da SM-1, dentro da busca). F: cadastro às 03:00Z de 01/11 (meia-noite em SP).
 *       G: cadastro às 02:59:59Z de 01/11 (31/10 em SP, fora).
 * </ul>
 *
 * Visitantes: V1 com duas sessões e o Estágio 1 de duas Unidades; V2 com sessão e o Estágio 1; V4
 * só com o Estágio 1; V3 com sessão em 12/11 (fora).
 *
 * <p>À mão: cadastrados 5 (A, B, C, E, F), do Visitante 2 (A, C); sessões 3; Visitantes com o
 * Estágio 1: 3 (V1 conta uma vez); ativos (04/11 a 10/11) 2 (B, C; B conta uma vez); Estágios de
 * Alunos 2; Unidades 2 (A, D); dias por Aluno (A 2, B 3, C 1, D 1) 7 ÷ 4 = 1,75 → 1,8 (sem o fuso,
 * D teria 2 e daria 2,0); Falas 3 respondidas e 2 puladas; pesquisa 2 respostas, confiança 4,0,
 * geral 4,5. SM-1 2 ÷ 5 (A, B) = 40,0; SM-2 2 ÷ 3 = 66,7; SM-3 5; SM-4 3 ÷ 5 (A, B, C) = 60,0; SM-5
 * 3 ÷ 5 = 60,0; SM-6 1 ÷ 2 = 50,0.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
class UsageIndicatorsMongoIT {

    private static final String VERSION = "sha256:" + "a".repeat(64);

    private static final String A = "aaaaaaaa-0000-4000-8000-00000000000a";

    private static final String B = "bbbbbbbb-0000-4000-8000-00000000000b";

    private static final String C = "cccccccc-0000-4000-8000-00000000000c";

    private static final String D = "dddddddd-0000-4000-8000-00000000000d";

    private static final String E = "eeeeeeee-0000-4000-8000-00000000000e";

    private static final String F = "ffffffff-0000-4000-8000-00000000000f";

    private static final String G = "99999999-0000-4000-8000-000000000009";

    private static final String V1 = "11111111-0000-4000-8000-000000000001";

    private static final String V2 = "22222222-0000-4000-8000-000000000002";

    private static final String V3 = "33333333-0000-4000-8000-000000000003";

    private static final String V4 = "44444444-0000-4000-8000-000000000004";

    /**
     * As linhas da planilha, na ordem, escritas à mão: a mesma lista literal do {@code
     * usage-indicators.test.tsx} do App (a tela mostra as linhas 1 a 19). Mudou um rótulo, mude os
     * dois testes.
     */
    private static final List<String> CSV_LABELS =
            List.of(
                    "Período",
                    "SM-1 Concluíram uma Unidade em até 30 dias (aproximação, %)",
                    "SM-2 Conversão de Visitante (%)",
                    "SM-3 Alcance (Alunos cadastrados)",
                    "SM-4 Voltaram em 2 dias na primeira semana (%)",
                    "SM-5 Falas respondidas (%)",
                    "SM-6 Confiança 4 ou 5 (%)",
                    "Alunos cadastrados",
                    "Cadastros vindos do Visitante",
                    "Sessões de Visitante",
                    "Visitantes que concluíram o Estágio 1",
                    "Alunos ativos (7 dias até o fim do período)",
                    "Estágios concluídos por Alunos",
                    "Unidades concluídas",
                    "Dias com Atividade concluída por Aluno (média)",
                    "Falas respondidas",
                    "Falas puladas",
                    "Respostas da pesquisa",
                    "Confiança (média)",
                    "Nota geral (média)",
                    "Confiança: respostas com nota 1",
                    "Confiança: respostas com nota 2",
                    "Confiança: respostas com nota 3",
                    "Confiança: respostas com nota 4",
                    "Confiança: respostas com nota 5",
                    "Nota geral: respostas com nota 1",
                    "Nota geral: respostas com nota 2",
                    "Nota geral: respostas com nota 3",
                    "Nota geral: respostas com nota 4",
                    "Nota geral: respostas com nota 5");

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);

    private static final LocalDate TO = LocalDate.of(2026, 11, 10);

    @Autowired private MongoTemplate mongo;

    @Autowired private EventStore store;

    @Autowired private UsageReports reports;

    @BeforeEach
    void cleanCollection() {
        this.mongo.remove(new Query(), "events");
    }

    @Test
    void theNumbersMatchTheHandCount() {
        sample();

        UsageIndicators indicators = this.reports.indicators(this.reports.period(FROM, TO));

        assertThat(indicators.from()).isEqualTo(FROM);
        assertThat(indicators.to()).isEqualTo(TO);
        assertThat(indicators.activeFrom()).isEqualTo(LocalDate.of(2026, 11, 4));
        assertThat(indicators.registrations()).isEqualTo(new UsageIndicators.Registrations(5, 2));
        assertThat(indicators.visitors()).isEqualTo(new UsageIndicators.Visitors(3, 3));
        assertThat(indicators.progress()).isEqualTo(new UsageIndicators.Progress(2, 2, 2, 1.8));
        assertThat(indicators.speech()).isEqualTo(new UsageIndicators.Speech(3, 2));
        assertThat(indicators.survey().responses()).isEqualTo(2);
        assertThat(indicators.survey().averageConfidence()).isEqualTo(4.0);
        assertThat(indicators.survey().averageOverall()).isEqualTo(4.5);
        assertThat(indicators.survey().confidence())
                .extracting(UsageIndicators.ScoreCount::count)
                .containsExactly(0L, 0L, 1L, 0L, 1L);
        assertThat(indicators.survey().overall())
                .extracting(UsageIndicators.ScoreCount::count)
                .containsExactly(0L, 0L, 0L, 1L, 1L);
        assertThat(indicators.successMetrics())
                .isEqualTo(new UsageIndicators.SuccessMetrics(40.0, 66.7, 5, 60.0, 60.0, 50.0));
    }

    @Test
    void aRegistrationAt2330InSaoPauloOnTheLastDayCounts() {
        registered(C, "2026-11-11T02:30:00Z", false);
        registered(G, "2026-11-11T03:00:00Z", false);

        UsageIndicators indicators = this.reports.indicators(this.reports.period(FROM, TO));

        assertThat(indicators.registrations().students()).isEqualTo(1);
        assertThat(
                        this.reports
                                .indicators(this.reports.period(TO.plusDays(1), TO.plusDays(1)))
                                .registrations()
                                .students())
                .isEqualTo(1);
    }

    @Test
    void anEmptyPeriodIsAllZerosAndNullAverages() {
        sample();

        UsageIndicators indicators =
                this.reports.indicators(
                        this.reports.period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));

        assertThat(indicators.registrations()).isEqualTo(new UsageIndicators.Registrations(0, 0));
        assertThat(indicators.visitors()).isEqualTo(new UsageIndicators.Visitors(0, 0));
        assertThat(indicators.progress()).isEqualTo(new UsageIndicators.Progress(0, 0, 0, null));
        assertThat(indicators.speech()).isEqualTo(new UsageIndicators.Speech(0, 0));
        assertThat(indicators.survey().responses()).isZero();
        assertThat(indicators.survey().averageConfidence()).isNull();
        assertThat(indicators.survey().averageOverall()).isNull();
        assertThat(indicators.successMetrics())
                .isEqualTo(new UsageIndicators.SuccessMetrics(null, null, 0, null, null, null));
    }

    @Test
    void anInvalidPeriodIs400() {
        LocalDate today = LocalDate.now(UsagePeriod.ZONE);
        for (LocalDate[] period :
                List.of(
                        new LocalDate[] {TO, FROM},
                        new LocalDate[] {today, today.plusDays(1)},
                        new LocalDate[] {today.minusDays(366), today})) {
            assertThatThrownBy(() -> this.reports.period(period[0], period[1]))
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo("VALIDATION_FAILED"));
        }
        assertThat(this.reports.period(today.minusDays(365), today).to()).isEqualTo(today);
    }

    @Test
    void theSpreadsheetHasTheSameNumbersAndNoIdentifier() {
        sample();

        String csv =
                new String(
                        this.reports.csv(this.reports.indicators(this.reports.period(FROM, TO))),
                        StandardCharsets.UTF_8);

        assertThat(csv).startsWith("﻿Período;01/11/2026 a 10/11/2026\r\n");
        assertThat(csv)
                .contains(
                        UsageLabels.SM1 + ";40,0\r\n",
                        UsageLabels.SM2 + ";66,7\r\n",
                        UsageLabels.SM3 + ";5\r\n",
                        UsageLabels.SM4 + ";60,0\r\n",
                        UsageLabels.SM5 + ";60,0\r\n",
                        UsageLabels.SM6 + ";50,0\r\n",
                        UsageLabels.STUDENTS + ";5\r\n",
                        UsageLabels.FROM_VISITOR + ";2\r\n",
                        UsageLabels.VISITOR_SESSIONS + ";3\r\n",
                        UsageLabels.VISITOR_STAGE_1 + ";3\r\n",
                        UsageLabels.ACTIVE_STUDENTS + ";2\r\n",
                        UsageLabels.STAGES + ";2\r\n",
                        UsageLabels.UNITS + ";2\r\n",
                        UsageLabels.ACTIVITY_DAYS + ";1,8\r\n",
                        UsageLabels.SPEECH_ANSWERED + ";3\r\n",
                        UsageLabels.SPEECH_SKIPPED + ";2\r\n",
                        UsageLabels.SURVEY_RESPONSES + ";2\r\n",
                        UsageLabels.CONFIDENCE_AVERAGE + ";4,0\r\n",
                        UsageLabels.OVERALL_AVERAGE + ";4,5\r\n",
                        UsageLabels.confidenceScore(3) + ";1\r\n",
                        UsageLabels.overallScore(4) + ";1\r\n");
        assertThat(csv.lines()).hasSize(30).allMatch(line -> line.split(";", -1).length == 2);
        assertThat(csv.substring(1).lines().map(line -> line.split(";", -1)[0]).toList())
                .containsExactlyElementsOf(CSV_LABELS);
        for (String id : List.of(A, B, C, D, E, F, G, V1, V2, V3, V4)) {
            assertThat(csv).doesNotContain(id);
        }
        assertThat(csv).doesNotContain("@");

        String empty =
                new String(
                        this.reports.csv(
                                this.reports.indicators(
                                        this.reports.period(
                                                LocalDate.of(2026, 1, 1),
                                                LocalDate.of(2026, 1, 1)))),
                        StandardCharsets.UTF_8);
        assertThat(empty).contains(UsageLabels.SM1 + ";\r\n", UsageLabels.STUDENTS + ";0\r\n");
    }

    @Test
    void theTypeOccurredAtIndexExists() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("events").listIndexes().into(indexes);
        assertThat(indexes)
                .anySatisfy(index -> {
                    assertThat(index.getString("name")).isEqualTo("type_occurredAt");
                    assertThat(index.get("key", Document.class))
                            .isEqualTo(new Document("type", 1).append("occurredAt", 1));
                });
    }

    private void sample() {
        registered(A, "2026-11-01T13:00:00Z", true);
        activity(A, "2026-11-01T14:00:00Z", "speech", "GRADED");
        activity(A, "2026-11-02T14:00:00Z", "speech", "SKIPPED");
        activity(A, "2026-11-02T15:00:00Z", "choice", "GRADED");
        studentStage(A, "2026-11-02T15:01:00Z");
        unit(A, "2026-11-05T12:00:00Z");
        survey(A, "2026-11-05T12:05:00Z", 5, 4);

        registered(B, "2026-11-03T12:00:00Z", false);
        activity(B, "2026-11-03T12:30:00Z", "speech", "GRADED");
        activity(B, "2026-11-03T12:40:00Z", "speech", "GRADED");
        activity(B, "2026-11-08T12:00:00Z", "choice", "GRADED");
        activity(B, "2026-11-09T12:00:00Z", "choice", "GRADED");
        studentStage(B, "2026-11-08T12:01:00Z");
        survey(B, "2026-11-08T12:05:00Z", 3, 5);
        unit(B, "2026-11-20T12:00:00Z");

        registered(C, "2026-11-11T02:30:00Z", true);
        activity(C, "2026-11-11T02:40:00Z", "choice", "GRADED");
        activity(C, "2026-11-16T12:00:00Z", "choice", "GRADED");

        registered(D, "2026-10-31T12:00:00Z", false);
        activity(D, "2026-11-02T12:00:00Z", "speech", "SKIPPED");
        activity(D, "2026-11-03T01:00:00Z", "choice", "GRADED");
        unit(D, "2026-11-04T12:00:00Z");
        survey(D, "2026-11-15T12:00:00Z", 1, 1);

        registered(E, "2026-11-09T12:00:00Z", false);
        activity(E, "2026-11-11T12:00:00Z", "choice", "GRADED");
        activity(E, "2026-11-16T12:00:00Z", "choice", "GRADED");
        unit(E, "2026-12-09T12:00:01Z");
        registered(F, "2026-11-01T03:00:00Z", false);
        registered(G, "2026-11-01T02:59:59Z", false);

        visitor(EventType.VISITOR_SESSION_STARTED, V1, "2026-11-01T12:00:00Z");
        visitor(EventType.VISITOR_SESSION_STARTED, V1, "2026-11-02T12:00:00Z");
        visitor(EventType.STAGE_COMPLETED, V1, "2026-11-02T12:30:00Z");
        visitor(EventType.STAGE_COMPLETED, V1, "2026-11-03T12:30:00Z", "unit-2");
        visitor(EventType.VISITOR_SESSION_STARTED, V2, "2026-11-05T12:00:00Z");
        visitor(EventType.STAGE_COMPLETED, V2, "2026-11-05T12:30:00Z");
        visitor(EventType.STAGE_COMPLETED, V4, "2026-11-06T12:30:00Z");
        visitor(EventType.VISITOR_SESSION_STARTED, V3, "2026-11-12T12:00:00Z");
    }

    private void registered(String metricsId, String at, boolean fromVisitor) {
        append(
                new Event(
                        EventType.STUDENT_REGISTERED,
                        Instant.parse(at),
                        null,
                        null,
                        null,
                        null,
                        null,
                        metricsId,
                        fromVisitor));
    }

    private void activity(String metricsId, String at, String type, String outcome) {
        append(
                new Event(
                        EventType.ACTIVITY_COMPLETED,
                        Instant.parse(at),
                        null,
                        "unit-1",
                        VERSION,
                        "act-" + at,
                        null,
                        metricsId,
                        null,
                        outcome,
                        type,
                        "GRADED".equals(outcome) ? 100 : null,
                        true,
                        false,
                        1000L));
    }

    private void studentStage(String metricsId, String at) {
        append(
                new Event(
                        EventType.STAGE_COMPLETED,
                        Instant.parse(at),
                        null,
                        "unit-1",
                        VERSION,
                        null,
                        "stage-1",
                        metricsId,
                        null));
    }

    private void unit(String metricsId, String at) {
        append(
                new Event(
                        EventType.UNIT_COMPLETED,
                        Instant.parse(at),
                        null,
                        null,
                        null,
                        null,
                        null,
                        metricsId,
                        null));
    }

    private void survey(String metricsId, String at, int confidence, int overall) {
        append(
                new Event(
                        EventType.SURVEY_ANSWERED,
                        Instant.parse(at),
                        null,
                        null,
                        null,
                        null,
                        null,
                        metricsId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        confidence,
                        overall));
    }

    private void visitor(EventType type, String deviceId, String at) {
        visitor(type, deviceId, at, "unit-1");
    }

    private void visitor(EventType type, String deviceId, String at, String unitKey) {
        boolean stage = type == EventType.STAGE_COMPLETED;
        append(
                new Event(
                        type,
                        Instant.parse(at),
                        deviceId,
                        stage ? unitKey : null,
                        stage ? VERSION : null,
                        null,
                        stage ? "stage-1" : null));
    }

    private void append(Event event) {
        assertThat(this.store.append(event)).isTrue();
    }
}
