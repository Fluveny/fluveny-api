package com.fluveny.fluveny_backend.survey.infrastructure;

import java.util.Date;
import java.util.Optional;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * {@code survey_responses} no Mongo (história 3.10): um documento por {@code userId}, com índice
 * único ({@link SurveyIndexes}) e sem TTL. A segunda resposta esbarra no índice e o {@link #insert}
 * devolve {@code false}; dentro de uma transação, o servidor já a abortou, e quem a abriu desfaz. O
 * comentário só existe aqui: nunca vai para o log nem para {@code events}.
 */
@Repository
class MongoSurveyResponseStore implements SurveyResponseStore {

    static final String COLLECTION = "survey_responses";

    private final MongoTemplate mongo;

    MongoSurveyResponseStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public boolean insert(SurveyResponse response) {
        Document document =
                new Document("userId", response.userId())
                        .append("confidence", response.confidence())
                        .append("overall", response.overall());
        if (response.comment() != null) {
            document.append("comment", response.comment());
        }
        document.append("answeredAt", Date.from(response.answeredAt()));
        try {
            this.mongo.insert(document, COLLECTION);
            return true;
        } catch (DuplicateKeyException ex) {
            // O Aluno já respondeu: vale a primeira. A mensagem traz o userId e não vai ao log.
            return false;
        }
    }

    @Override
    public Optional<SurveyResponse> find(String userId) {
        Document found = this.mongo.findOne(byUser(userId), Document.class, COLLECTION);
        if (found == null) {
            return Optional.empty();
        }
        return Optional.of(
                new SurveyResponse(
                        found.getString("userId"),
                        found.getInteger("confidence"),
                        found.getInteger("overall"),
                        found.getString("comment"),
                        found.getDate("answeredAt").toInstant()));
    }

    @Override
    public void deleteAllFor(String userId) {
        this.mongo.remove(byUser(userId), COLLECTION);
    }

    private static Query byUser(String userId) {
        return Query.query(Criteria.where("userId").is(userId));
    }
}
