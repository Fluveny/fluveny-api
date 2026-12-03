package com.fluveny.fluveny_backend.survey.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.survey.SurveyAnswer;
import com.fluveny.fluveny_backend.survey.SurveyResponses;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code survey_responses} contra o Mongo 8 (história 3.10): o índice único por {@code userId}, a
 * resposta e o {@code SURVEY_ANSWERED} na mesma transação (uma falha no evento não grava a
 * resposta), a corrida de duas respostas e a exclusão por Aluno.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({LocalMongoContainer.class, SurveyMongoIT.FailableEvents.class})
class SurveyMongoIT {

    @Autowired private MongoTemplate mongo;

    @Autowired private SurveyIndexes indexes;

    @Autowired private SurveyResponses responses;

    @Autowired private SurveyResponseStore store;

    /** O {@code EventStore} real, que lança quando {@link #FAIL} está ligado. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FailableEvents {

        static final AtomicBoolean FAIL = new AtomicBoolean();

        @Bean
        @Primary
        EventStore failableEventStore(@Qualifier("mongoEventStore") EventStore real) {
            return event -> {
                if (FAIL.get()) {
                    throw new IllegalStateException("falha injetada em events");
                }
                return real.append(event);
            };
        }
    }

    /** Apaga só os documentos: os índices ficam os da partida ({@code OnStartup}). */
    @BeforeEach
    void clean() {
        this.mongo.remove(new Query(), MongoSurveyResponseStore.COLLECTION);
        this.mongo.remove(new Query(), "events");
        FailableEvents.FAIL.set(false);
    }

    @AfterEach
    void reset() {
        FailableEvents.FAIL.set(false);
    }

    private List<Document> all(String collection) {
        List<Document> found = new ArrayList<>();
        this.mongo.getCollection(collection).find().into(found);
        return found;
    }

    private List<Document> surveyEvents() {
        return all("events").stream()
                .filter(event -> "SURVEY_ANSWERED".equals(event.getString("type")))
                .toList();
    }

    @Test
    void theUserIndexIsUniqueAndEnsureIsIdempotent() {
        this.indexes.ensure();
        List<Document> found = new ArrayList<>();
        this.mongo.getCollection(MongoSurveyResponseStore.COLLECTION).listIndexes().into(found);
        Document index =
                found.stream()
                        .filter(i -> SurveyIndexes.USER_UNIQUE_INDEX.equals(i.getString("name")))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Índice ausente"));
        assertThat(index.getBoolean("unique")).isTrue();
        assertThat(index.get("key", Document.class).keySet()).containsExactly("userId");
    }

    @Test
    void theAnswerAndTheEventAreStoredWithOnlyTheirFields() {
        UUID metricsId = UUID.randomUUID();
        this.responses.answer("user-1", metricsId, new SurveyAnswer(4, 5, "  Great  "));

        List<Document> stored = all(MongoSurveyResponseStore.COLLECTION);
        assertThat(stored).hasSize(1);
        assertThat(stored.getFirst().keySet())
                .containsExactlyInAnyOrder(
                        "_id", "userId", "confidence", "overall", "comment", "answeredAt");
        assertThat(stored.getFirst().getString("comment")).isEqualTo("Great");
        assertThat(this.store.find("user-1"))
                .hasValueSatisfying(response -> {
                    assertThat(response.confidence()).isEqualTo(4);
                    assertThat(response.overall()).isEqualTo(5);
                });

        List<Document> events = surveyEvents();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().keySet())
                .containsExactlyInAnyOrder(
                        "_id", "type", "occurredAt", "metricsId", "confidence", "overall");
        assertThat(events.getFirst().getString("metricsId")).isEqualTo(metricsId.toString());
        assertThat(events.getFirst().getInteger("confidence")).isEqualTo(4);
        assertThat(events.getFirst().getInteger("overall")).isEqualTo(5);
        assertThat(events.getFirst().toJson()).doesNotContain("Great", "user-1");
    }

    @Test
    void withoutCommentTheFieldIsAbsent() {
        this.responses.answer("user-1", UUID.randomUUID(), new SurveyAnswer(1, 2, "   "));
        assertThat(all(MongoSurveyResponseStore.COLLECTION).getFirst().containsKey("comment"))
                .isFalse();
    }

    @Test
    void theSecondAnswerIs409AndWritesNothing() {
        UUID metricsId = UUID.randomUUID();
        this.responses.answer("user-1", metricsId, new SurveyAnswer(4, 5, null));

        assertThatThrownBy(() ->
                        this.responses.answer("user-1", metricsId, new SurveyAnswer(1, 1, "x")))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SURVEY_ALREADY_ANSWERED"));

        assertThat(all(MongoSurveyResponseStore.COLLECTION)).hasSize(1);
        assertThat(all(MongoSurveyResponseStore.COLLECTION).getFirst().getInteger("confidence"))
                .isEqualTo(4);
        assertThat(surveyEvents()).hasSize(1);
    }

    @Test
    void parallelAnswersStoreOneResponseAndOneEvent() throws Exception {
        UUID metricsId = UUID.randomUUID();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            try {
                                this.responses.answer(
                                        "user-1", metricsId, new SurveyAnswer(3, 4, null));
                                return "OK";
                            } catch (ApiException ex) {
                                return ex.getCode();
                            }
                        }));
            }
            start.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get());
            }
            assertThat(outcomes.stream().filter("OK"::equals)).hasSize(1);
            assertThat(outcomes.stream().filter("SURVEY_ALREADY_ANSWERED"::equals))
                    .hasSize(threads - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(all(MongoSurveyResponseStore.COLLECTION)).hasSize(1);
        assertThat(surveyEvents()).hasSize(1);
    }

    @Test
    void aFailingEventRollsTheAnswerBackAndTheAppCanRetry() {
        UUID metricsId = UUID.randomUUID();
        FailableEvents.FAIL.set(true);

        assertThatThrownBy(() ->
                        this.responses.answer("user-1", metricsId, new SurveyAnswer(4, 5, "hi")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(all(MongoSurveyResponseStore.COLLECTION)).isEmpty();
        assertThat(surveyEvents()).isEmpty();

        FailableEvents.FAIL.set(false);
        this.responses.answer("user-1", metricsId, new SurveyAnswer(4, 5, "hi"));
        assertThat(all(MongoSurveyResponseStore.COLLECTION)).hasSize(1);
        assertThat(surveyEvents()).hasSize(1);
    }

    @Test
    void deleteAllForRemovesOnlyThatStudent() {
        this.responses.answer("user-1", UUID.randomUUID(), new SurveyAnswer(4, 5, null));
        this.responses.answer("user-2", UUID.randomUUID(), new SurveyAnswer(2, 3, null));

        this.store.deleteAllFor("user-1");

        assertThat(this.store.find("user-1")).isEmpty();
        assertThat(this.store.find("user-2")).isPresent();
        assertThat(surveyEvents()).hasSize(2);
    }
}
