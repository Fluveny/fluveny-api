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

/**
 * {@code badges}: um documento por {@code (userId, badgeKey)}, com índice único ({@link
 * LearningIndexes}) e sem TTL (história 3.9). A gravação é um {@code upsert} só com {@code
 * $setOnInsert}: com o Badge lá, nada muda e nada lança (o que vale também dentro da transação da
 * conclusão da Unidade); dois {@code upsert}s ao mesmo tempo, fora de transação, esbarram na chave
 * única, e o perdedor fica sem gravar.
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
                        .setOnInsert("skippedCount", badge.skippedCount());
        try {
            return this.mongo.upsert(query, update, COLLECTION).getUpsertedId() != null;
        } catch (DuplicateKeyException ex) {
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
                document.getInteger("skippedCount", 0));
    }
}
