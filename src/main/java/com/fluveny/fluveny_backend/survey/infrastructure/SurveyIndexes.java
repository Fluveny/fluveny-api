package com.fluveny.fluveny_backend.survey.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/**
 * Coleção e índice de {@code survey}, criados na partida e de forma idempotente (AD-3, história
 * 3.10): em {@code survey_responses}, o índice único {@code userId_unique}, que garante uma
 * resposta por Aluno, inclusive em envios simultâneos. A coleção nasce aqui porque a gravação roda
 * numa transação.
 *
 * <p>Testes {@code @SpringBootTest} sem Mongo desligam com {@code
 * fluveny.mongo.indexes-on-startup=false}; o carregador local chama {@link #ensure()} de novo,
 * porque o {@code mise run reset} apaga o banco com os índices.
 */
@Component
public class SurveyIndexes {

    static final String USER_UNIQUE_INDEX = "userId_unique";

    private final MongoTemplate mongo;

    SurveyIndexes(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Cria a coleção e o índice, se faltam. */
    public void ensure() {
        String collection = MongoSurveyResponseStore.COLLECTION;
        if (!this.mongo.collectionExists(collection)) {
            this.mongo.createCollection(collection);
        }
        this.mongo
                .indexOps(collection)
                .createIndex(
                        new Index()
                                .on("userId", Sort.Direction.ASC)
                                .unique()
                                .named(USER_UNIQUE_INDEX));
    }

    @Component
    @ConditionalOnProperty(
            name = "fluveny.mongo.indexes-on-startup",
            havingValue = "true",
            matchIfMissing = true)
    static class OnStartup {

        private final SurveyIndexes indexes;

        OnStartup(SurveyIndexes indexes) {
            this.indexes = indexes;
        }

        @EventListener(ApplicationReadyEvent.class)
        void createIndexes() {
            this.indexes.ensure();
        }
    }
}
