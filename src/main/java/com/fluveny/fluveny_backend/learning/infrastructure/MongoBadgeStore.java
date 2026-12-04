package com.fluveny.fluveny_backend.learning.infrastructure;

import com.fluveny.fluveny_backend.learning.student.BadgeStore;
import com.fluveny.fluveny_backend.learning.student.EarnedBadge;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * {@code badges}: um documento por {@code (userId, badgeKey)}, com índice único ({@link
 * LearningIndexes}) e sem TTL (história 3.9). A gravação é um {@code upsert} só com {@code
 * $setOnInsert}: com o Badge já gravado e visível, nada muda e nada lança. Dois {@code upsert}s ao
 * mesmo tempo esbarram na chave única: fora de transação, o perdedor fica sem gravar; dentro de
 * uma, o erro sobe (a transação já foi abortada no servidor) e quem a abriu refaz ou desfaz.
 */
@Repository
class MongoBadgeStore implements BadgeStore {

    static final String COLLECTION = "badges";

    private final MongoTemplate mongo;

    MongoBadgeStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public boolean insertIfAbsent(EarnedBadge badge) {
        Query query =
                Query.query(
                        Criteria.where("userId")
                                .is(badge.userId())
                                .and("badgeKey")
                                .is(badge.badgeKey()));
        Update update =
                new Update()
                        .setOnInsert("unitKey", badge.unitKey())
                        .setOnInsert("versionId", badge.versionId())
                        .setOnInsert("name", badge.name())
                        .setOnInsert("mediaKey", badge.mediaKey())
                        .setOnInsert("criteria", badge.criteria())
                        .setOnInsert("earnedAt", Date.from(badge.earnedAt()))
                        .setOnInsert("skippedCount", badge.skippedCount())
                        .setOnInsert("rule", badge.ruleType());
        try {
            return this.mongo.upsert(query, update, COLLECTION).getUpsertedId() != null;
        } catch (DuplicateKeyException ex) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                // Na transação, o erro já abortou a transação no servidor: sobe para desfazer.
                throw ex;
            }
            // O outro upsert criou o Badge entre a busca e o insert.
            return false;
        }
    }

    @Override
    public List<EarnedBadge> findByUser(String userId) {
        List<EarnedBadge> found = new ArrayList<>();
        Query query =
                Query.query(Criteria.where("userId").is(userId)).with(Sort.by("earnedAt", "_id"));
        this.mongo
                .find(query, Document.class, COLLECTION)
                .forEach(document -> found.add(toBadge(document)));
        return found;
    }

    @Override
    public void deleteAllFor(String userId) {
        this.mongo.remove(Query.query(Criteria.where("userId").is(userId)), COLLECTION);
    }

    private static EarnedBadge toBadge(Document document) {
        Date earnedAt = document.getDate("earnedAt");
        return new EarnedBadge(
                document.getString("userId"),
                document.getString("badgeKey"),
                document.getString("unitKey"),
                document.getString("versionId"),
                document.getString("name"),
                document.getString("mediaKey"),
                document.getString("criteria"),
                (earnedAt == null) ? null : earnedAt.toInstant(),
                document.getInteger("skippedCount", 0),
                document.getString("rule"));
    }
}
