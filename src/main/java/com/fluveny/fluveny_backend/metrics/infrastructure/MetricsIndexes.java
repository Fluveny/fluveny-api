package com.fluveny.fluveny_backend.metrics.infrastructure;

import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.stereotype.Component;

/**
 * Coleção e índices de {@code metrics}, criados na partida e de forma idempotente (AD-14): em
 * {@code events}, o índice único parcial do {@code stageCompletionKey}, que só o {@code
 * STAGE_COMPLETED} tem (história 1.20), o {@code {type: 1, occurredAt: 1}} das agregações dos
 * indicadores por período (história 5.1), o {@code {type: 1, unitKey: 1}} dos indicadores de
 * conteúdo por Unidade e o {@code {type: 1, metricsId: 1, occurredAt: -1}} do último início de cada
 * Aluno (história 5.2).
 *
 * <p>Testes {@code @SpringBootTest} sem Mongo desligam com {@code
 * fluveny.mongo.indexes-on-startup=false}; o carregador local chama {@link #ensure()} de novo,
 * porque o {@code mise run reset} apaga o banco com os índices.
 */
@Component
public class MetricsIndexes {

    static final String STAGE_COMPLETION_INDEX = "stageCompletionKey_unique";

    static final String TYPE_OCCURRED_AT_INDEX = "type_occurredAt";

    static final String TYPE_UNIT_KEY_INDEX = "type_unitKey";

    static final String TYPE_METRICS_ID_OCCURRED_AT_INDEX = "type_metricsId_occurredAt";

    private final MongoTemplate mongo;

    MetricsIndexes(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Cria a coleção e os índices que faltam. */
    public void ensure() {
        String collection = MongoEventStore.COLLECTION;
        if (!this.mongo.collectionExists(collection)) {
            this.mongo.createCollection(collection);
        }
        this.mongo
                .indexOps(collection)
                .createIndex(
                        new Index()
                                .on(MongoEventStore.STAGE_COMPLETION_KEY, Sort.Direction.ASC)
                                .unique()
                                .partial(
                                        PartialIndexFilter.of(
                                                new Document(
                                                        MongoEventStore.STAGE_COMPLETION_KEY,
                                                        new Document("$exists", true))))
                                .named(STAGE_COMPLETION_INDEX));
        this.mongo
                .indexOps(collection)
                .createIndex(
                        new Index()
                                .on("type", Sort.Direction.ASC)
                                .on("occurredAt", Sort.Direction.ASC)
                                .named(TYPE_OCCURRED_AT_INDEX));
        this.mongo
                .indexOps(collection)
                .createIndex(
                        new Index()
                                .on("type", Sort.Direction.ASC)
                                .on("unitKey", Sort.Direction.ASC)
                                .named(TYPE_UNIT_KEY_INDEX));
        this.mongo
                .indexOps(collection)
                .createIndex(
                        new Index()
                                .on("type", Sort.Direction.ASC)
                                .on("metricsId", Sort.Direction.ASC)
                                .on("occurredAt", Sort.Direction.DESC)
                                .named(TYPE_METRICS_ID_OCCURRED_AT_INDEX));
    }

    @Component
    @ConditionalOnProperty(
            name = "fluveny.mongo.indexes-on-startup",
            havingValue = "true",
            matchIfMissing = true)
    static class OnStartup {

        private final MetricsIndexes indexes;

        OnStartup(MetricsIndexes indexes) {
            this.indexes = indexes;
        }

        @EventListener(ApplicationReadyEvent.class)
        void createIndexes() {
            this.indexes.ensure();
        }
    }
}
