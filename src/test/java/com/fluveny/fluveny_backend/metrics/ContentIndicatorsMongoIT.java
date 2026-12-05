package com.fluveny.fluveny_backend.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.metrics.infrastructure.Event;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
 * Indicadores de conteúdo contra o Mongo 8 (história 5.2): um conjunto de eventos de exemplo da
 * {@code unit-1} com a contagem feita à mão, a Unidade sem eventos, o {@code unitKey} vazio e o os
 * índices {@code type_unitKey} e {@code type_metricsId_occurredAt}. As horas são relativas ao
 * {@link Clock} da aplicação, o mesmo do {@link ContentReports}.
 *
 * <p>Alunos:
 *
 * <ul>
 *   <li>A: inicia {@code choice-1} há 10 dias e a conclui corrigida com 80 (primeira); refaz com
 *       100 ({@code firstAttempt=false}: não muda nada). Inicia {@code speech-1} há 9 dias e pula
 *       ("Não posso falar agora"). Inicia {@code gaps-1} há 8 dias e para: abandono em {@code
 *       gaps-1}.
 *   <li>B: inicia {@code choice-1} há 8 dias, sem concluir, e depois {@code speech-1} há 3 dias,
 *       que conclui com 100: não abandona {@code choice-1} (iniciou outra depois).
 *   <li>C: inicia {@code gaps-1} há 6 dias e para: recente, não conta.
 *   <li>D: inicia {@code choice-1} há 20 dias e a conclui com 100 e Extra Help; inicia {@code
 *       old-key} (fora da Versão publicada) há 15 dias e a conclui com 50.
 *   <li>E: inicia {@code gaps-1} há 30 dias e depois uma Atividade da {@code unit-2} há 25 dias: a
 *       última iniciada é de outra Unidade, não conta.
 *   <li>F: inicia {@code choice-1} há 12 dias e a conclui com 100 (primeira); inicia {@code
 *       choice-1} de novo há 9 dias e para: a última conclusão vem antes do último início, abandono
 *       em {@code choice-1}.
 *   <li>G: inicia {@code speech-1} há exatamente 7 dias e para: conta (a fronteira).
 *   <li>H: inicia {@code speech-1} há 7 dias menos 1 minuto e para: não conta.
 *   <li>Visitante V: inicia {@code choice-1} e {@code visitor-only}: a linha existe, sem números.
 * </ul>
 *
 * <p>À mão: {@code choice-1} iniciaram 3 (A, B, D), 2 primeiras, Resultado (80 + 100) ÷ 2 = 90,0,
 * Erro 1 ÷ 2 = 50,0, abandono 0 ÷ 3 = 0,0, Extra Help 1 ÷ 2 = 50,0, sem "Não posso falar"; {@code
 * gaps-1} iniciaram 3 (A, C, E), sem conclusão, abandono 1 ÷ 3 = 33,3; {@code old-key} 1, 1, 50,0,
 * 100,0, 0,0, 0,0; {@code speech-1} 2 (A, B), 2 primeiras, Resultado 100,0, Erro 0,0, abandono 0,0,
 * Extra Help 0,0, "Não posso falar" 1 ÷ 2 = 50,0; {@code visitor-only} 0, tudo nulo.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
class ContentIndicatorsMongoIT {

    private static final String VERSION = "sha256:" + "a".repeat(64);

    private static final String A = "aaaaaaaa-0000-4000-8000-00000000000a";

    private static final String B = "bbbbbbbb-0000-4000-8000-00000000000b";

    private static final String C = "cccccccc-0000-4000-8000-00000000000c";

    private static final String D = "dddddddd-0000-4000-8000-00000000000d";

    private static final String E = "eeeeeeee-0000-4000-8000-00000000000e";

    private static final String F = "ffffffff-0000-4000-8000-00000000000f";

    private static final String G = "99999999-0000-4000-8000-000000000009";

    private static final String H = "88888888-0000-4000-8000-000000000008";

    private static final String V = "11111111-0000-4000-8000-000000000001";

    @Autowired private MongoTemplate mongo;

    @Autowired private EventStore store;

    @Autowired private ContentReports reports;

    @Autowired private Clock clock;

    private Instant now;

    @BeforeEach
    void cleanCollection() {
        this.mongo.remove(new Query(), "events");
        this.now = this.clock.instant();
    }

    @Test
    void theColumnsMatchTheHandCount() {
        sample();

        ContentIndicators indicators = this.reports.indicators("unit-1");

        assertThat(indicators.unitKey()).isEqualTo("unit-1");
        assertThat(indicators.activities())
                .containsExactly(
                        new ContentIndicators.Activity(
                                "choice-1", "choice", 4, 3, 93.3, 33.3, 25.0, 33.3, null),
                        new ContentIndicators.Activity(
                                "gaps-1", null, 3, 0, null, null, 33.3, null, null),
                        new ContentIndicators.Activity(
                                "old-key", "choice", 1, 1, 50.0, 100.0, 0.0, 0.0, null),
                        new ContentIndicators.Activity(
                                "speech-1", "speech", 4, 2, 100.0, 0.0, 25.0, 0.0, 50.0),
                        new ContentIndicators.Activity(
                                "visitor-only", null, 0, 0, null, null, null, null, null));
    }

    @Test
    void aUnitWithoutEventsIsAnEmptyList() {
        sample();

        assertThat(this.reports.indicators("unit-9").activities()).isEmpty();
        assertThat(this.reports.indicators("unit-2").activities())
                .extracting(ContentIndicators.Activity::activityKey)
                .containsExactly("other");
    }

    @Test
    void aBlankUnitKeyIs400() {
        for (String unitKey : new String[] {null, "", "  "}) {
            assertThatThrownBy(() -> this.reports.indicators(unitKey))
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo("VALIDATION_FAILED"));
        }
    }

    @Test
    void theContentIndexesExist() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("events").listIndexes().into(indexes);
        assertThat(indexes)
                .anySatisfy(index -> {
                    assertThat(index.getString("name")).isEqualTo("type_unitKey");
                    assertThat(index.get("key", Document.class))
                            .isEqualTo(new Document("type", 1).append("unitKey", 1));
                })
                .anySatisfy(index -> {
                    assertThat(index.getString("name")).isEqualTo("type_metricsId_occurredAt");
                    assertThat(index.get("key", Document.class))
                            .isEqualTo(
                                    new Document("type", 1)
                                            .append("metricsId", 1)
                                            .append("occurredAt", -1));
                });
    }

    private void sample() {
        started(A, "unit-1", "choice-1", 10 * 24 * 60);
        completed(A, "choice-1", 10 * 24 * 60 - 1, "choice", "GRADED", 80, true, false);
        completed(A, "choice-1", 10 * 24 * 60 - 2, "choice", "GRADED", 100, false, false);
        started(A, "unit-1", "speech-1", 9 * 24 * 60);
        completed(A, "speech-1", 9 * 24 * 60 - 1, "speech", "SKIPPED", null, true, false);
        started(A, "unit-1", "gaps-1", 8 * 24 * 60);

        started(B, "unit-1", "choice-1", 8 * 24 * 60);
        started(B, "unit-1", "speech-1", 3 * 24 * 60);
        completed(B, "speech-1", 3 * 24 * 60 - 1, "speech", "GRADED", 100, true, false);

        started(C, "unit-1", "gaps-1", 6 * 24 * 60);

        started(D, "unit-1", "choice-1", 20 * 24 * 60);
        completed(D, "choice-1", 20 * 24 * 60 - 1, "choice", "GRADED", 100, true, true);
        started(D, "unit-1", "old-key", 15 * 24 * 60);
        completed(D, "old-key", 15 * 24 * 60 - 1, "choice", "GRADED", 50, true, false);

        started(E, "unit-1", "gaps-1", 30 * 24 * 60);
        started(E, "unit-2", "other", 25 * 24 * 60);

        started(F, "unit-1", "choice-1", 12 * 24 * 60);
        completed(F, "choice-1", 12 * 24 * 60 - 1, "choice", "GRADED", 100, true, false);
        started(F, "unit-1", "choice-1", 9 * 24 * 60);

        started(G, "unit-1", "speech-1", 7 * 24 * 60);
        started(H, "unit-1", "speech-1", 7 * 24 * 60 - 1);

        visitorStarted("choice-1", 5 * 24 * 60);
        visitorStarted("visitor-only", 5 * 24 * 60);
    }

    private Instant minutesAgo(long minutes) {
        return this.now.minus(Duration.ofMinutes(minutes));
    }

    private void started(String metricsId, String unitKey, String activityKey, long minutesAgo) {
        append(
                new Event(
                        EventType.ACTIVITY_STARTED,
                        minutesAgo(minutesAgo),
                        null,
                        unitKey,
                        VERSION,
                        activityKey,
                        null,
                        metricsId,
                        null));
    }

    private void visitorStarted(String activityKey, long minutesAgo) {
        append(
                new Event(
                        EventType.ACTIVITY_STARTED,
                        minutesAgo(minutesAgo),
                        V,
                        "unit-1",
                        VERSION,
                        activityKey,
                        null));
    }

    private void completed(
            String metricsId,
            String activityKey,
            long minutesAgo,
            String type,
            String outcome,
            Integer resultPct,
            boolean firstAttempt,
            boolean extraHelp) {
        append(
                new Event(
                        EventType.ACTIVITY_COMPLETED,
                        minutesAgo(minutesAgo),
                        null,
                        "unit-1",
                        VERSION,
                        activityKey,
                        null,
                        metricsId,
                        null,
                        outcome,
                        type,
                        resultPct,
                        firstAttempt,
                        extraHelp,
                        1000L));
    }

    private void append(Event event) {
        assertThat(this.store.append(event)).isTrue();
    }
}
