package com.fluveny.fluveny_backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Sobe o contexto inteiro contra o MongoDB 8 do {@link LocalMongoContainer} (NFR13). Não precisa de
 * {@code SPRING_DATA_MONGODB_URI}: a {@code @ServiceConnection} vence a propriedade. Por isso roda
 * fora do perfil {@code prod}, que exige a variável; o {@code MongoUriBindingIT} sobe o contexto no
 * {@code prod}.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
class ApplicationIT {

    @Autowired private MongoTemplate mongo;

    @Autowired private ApplicationContext context;

    @Test
    void contextLoads() {}

    /**
     * Os índices de {@code visitor_attempts} vêm do {@code LearningIndexes.OnStartup} (história
     * 1.12), fora do perfil local. Nenhum teste deste contexto apaga a coleção.
     */
    @Test
    void createsTheVisitorAttemptsIndexesOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("visitor_attempts").listIndexes().into(indexes);
        Document unique = byName(indexes, "deviceId_activityKey");
        assertThat(unique.getBoolean("unique")).isTrue();
        Document ttl = byName(indexes, "createdAt_ttl");
        assertThat(((Number) ttl.get("expireAfterSeconds")).longValue())
                .isEqualTo(90L * 24 * 60 * 60);
    }

    /** O índice único de {@code activity_results}, sem TTL, também da partida (história 2.4). */
    @Test
    void createsTheActivityResultsIndexOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("activity_results").listIndexes().into(indexes);
        Document unique = byName(indexes, "userId_unitKey_activityKey");
        assertThat(unique.getBoolean("unique")).isTrue();
        assertThat(unique.containsKey("expireAfterSeconds")).isFalse();
    }

    /** O índice único de {@code unit_progress}, sem TTL, também da partida (história 2.5). */
    @Test
    void createsTheUnitProgressIndexOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("unit_progress").listIndexes().into(indexes);
        Document unique = byName(indexes, "userId_unitKey");
        assertThat(unique.getBoolean("unique")).isTrue();
        assertThat(unique.containsKey("expireAfterSeconds")).isFalse();
    }

    /** O índice único de {@code badges}, sem TTL, também da partida (história 3.9). */
    @Test
    void createsTheBadgesIndexOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("badges").listIndexes().into(indexes);
        Document unique = byName(indexes, "userId_badgeKey");
        assertThat(unique.getBoolean("unique")).isTrue();
        assertThat(unique.containsKey("expireAfterSeconds")).isFalse();
    }

    /** O índice único de {@code survey_responses}, sem TTL, também da partida (história 3.10). */
    @Test
    void createsTheSurveyResponsesIndexOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("survey_responses").listIndexes().into(indexes);
        Document unique = byName(indexes, "userId_unique");
        assertThat(unique.getBoolean("unique")).isTrue();
        assertThat(unique.containsKey("expireAfterSeconds")).isFalse();
    }

    /** O índice único parcial de {@code events} vem do {@code MetricsIndexes.OnStartup} (1.20). */
    @Test
    void createsTheEventsIndexOnStartup() {
        List<Document> indexes = new ArrayList<>();
        this.mongo.getCollection("events").listIndexes().into(indexes);
        Document unique = byName(indexes, "stageCompletionKey_unique");
        assertThat(unique.getBoolean("unique")).isTrue();
        assertThat(unique.get("partialFilterExpression")).isNotNull();
    }

    /** A limpeza da 2.11 (história 2.12) roda na partida com as propriedades padrão. */
    @Test
    void registersTheGuardianConsentCleanupOnStartup() throws Exception {
        Class<?> onStartup =
                Class.forName(
                        "com.fluveny.fluveny_backend.account.GuardianConsentCleanup$OnStartup");
        assertThat(this.context.getBeanNamesForType(onStartup)).hasSize(1);
    }

    private static Document byName(List<Document> indexes, String name) {
        return indexes.stream()
                .filter(index -> name.equals(index.getString("name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Índice ausente: " + name));
    }
}
