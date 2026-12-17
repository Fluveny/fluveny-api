package com.fluveny.fluveny_backend.content.infrastructure;

import com.fluveny.fluveny_backend.content.draft.DraftKind;
import com.fluveny.fluveny_backend.content.draft.UnitDraftEntry;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.ActivityRemoval;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.StageRemoval.Outcome;
import com.fluveny.fluveny_backend.platform.events.TransientTransactions;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code unit_drafts} (AD-4, história 8.1): um documento por parte do rascunho, com {@code _id}
 * {@code <unitKey>:<kind>:<key>}. A importação grava todas as partes numa transação; a gravação de
 * uma parte é condicional ao {@code _id} e à {@code revision}, numa operação atômica do Mongo.
 */
@Repository
class MongoUnitDraftStore implements UnitDraftStore {

    static final String COLLECTION = "unit_drafts";

    private final MongoTemplate mongo;

    private final TransactionTemplate transaction;

    MongoUnitDraftStore(MongoTemplate mongo, PlatformTransactionManager transactionManager) {
        this.mongo = mongo;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public boolean insertAll(List<UnitDraftEntry> entries) {
        List<Document> documents = entries.stream().map(MongoUnitDraftStore::toDocument).toList();
        try {
            return TransientTransactions.run(
                    "Importação do rascunho",
                    () ->
                            this.transaction.execute(status -> {
                                this.mongo.insert(documents, COLLECTION);
                                return true;
                            }));
        } catch (DuplicateKeyException ex) {
            // Outra importação gravou a mesma parte antes; a transação desfez esta inteira.
            return false;
        }
    }

    @Override
    public List<UnitDraftEntry> findByUnit(String unitKey) {
        return this.mongo
                .find(
                        Query.query(Criteria.where("unitKey").is(unitKey)),
                        Document.class,
                        COLLECTION)
                .stream()
                .map(MongoUnitDraftStore::toEntry)
                .toList();
    }

    @Override
    public List<UnitDraftEntry> findUnits() {
        return this.mongo
                .find(
                        Query.query(Criteria.where("kind").is(DraftKind.UNIT.name())),
                        Document.class,
                        COLLECTION)
                .stream()
                .map(MongoUnitDraftStore::toEntry)
                .toList();
    }

    @Override
    public Optional<UnitDraftEntry> findById(String id) {
        return Optional.ofNullable(
                        this.mongo.findOne(
                                Query.query(Criteria.where("_id").is(id)),
                                Document.class,
                                COLLECTION))
                .map(MongoUnitDraftStore::toEntry);
    }

    @Override
    public boolean exists(String unitKey) {
        return this.mongo.exists(Query.query(Criteria.where("unitKey").is(unitKey)), COLLECTION);
    }

    @Override
    public Optional<UnitDraftEntry> updateIfRevision(
            String id, long expectedRevision, String json, String updatedBy, Instant updatedAt) {
        Document updated =
                this.mongo.findAndModify(
                        Query.query(
                                Criteria.where("_id").is(id).and("revision").is(expectedRevision)),
                        new Update()
                                .set("json", json)
                                .set("revision", expectedRevision + 1)
                                .set("updatedBy", updatedBy)
                                .set("updatedAt", Date.from(updatedAt)),
                        FindAndModifyOptions.options().returnNew(true),
                        Document.class,
                        COLLECTION);
        return Optional.ofNullable(updated).map(MongoUnitDraftStore::toEntry);
    }

    @Override
    public Optional<UnitDraftEntry> updateMediaIfRevision(
            String id, long expectedRevision, String media, String updatedBy, Instant updatedAt) {
        Document updated =
                this.mongo.findAndModify(
                        Query.query(
                                Criteria.where("_id")
                                        .is(id)
                                        .and("kind")
                                        .is(DraftKind.UNIT.name())
                                        .and("revision")
                                        .is(expectedRevision)),
                        new Update()
                                .set("media", media)
                                .set("revision", expectedRevision + 1)
                                .set("updatedBy", updatedBy)
                                .set("updatedAt", Date.from(updatedAt)),
                        FindAndModifyOptions.options().returnNew(true),
                        Document.class,
                        COLLECTION);
        return Optional.ofNullable(updated).map(MongoUnitDraftStore::toEntry);
    }

    @Override
    public Optional<UnitDraftEntry> insertStage(
            UnitDraftEntry stage,
            long unitRevision,
            String unitJson,
            String updatedBy,
            Instant updatedAt) {
        return insertChild(
                "Criação de Estágio do rascunho",
                stage,
                UnitDraftEntry.id(stage.unitKey(), DraftKind.UNIT, stage.unitKey()),
                unitRevision,
                unitJson,
                updatedBy,
                updatedAt);
    }

    @Override
    public Optional<UnitDraftEntry> insertActivity(
            UnitDraftEntry activity,
            String stageKey,
            long stageRevision,
            String stageJson,
            String updatedBy,
            Instant updatedAt) {
        return insertChild(
                "Criação de Atividade do rascunho",
                activity,
                UnitDraftEntry.id(activity.unitKey(), DraftKind.STAGE, stageKey),
                stageRevision,
                stageJson,
                updatedBy,
                updatedAt);
    }

    /**
     * Numa transação, troca o JSON da parte {@code parentId} se a revisão dela for {@code
     * parentRevision} e insere {@code child}; devolve a parte trocada, ou vazio se nada mudou.
     */
    private Optional<UnitDraftEntry> insertChild(
            String operation,
            UnitDraftEntry child,
            String parentId,
            long parentRevision,
            String parentJson,
            String updatedBy,
            Instant updatedAt) {
        Document document = toDocument(child);
        try {
            return TransientTransactions.run(
                    operation,
                    () ->
                            this.transaction.execute(status -> {
                                Optional<UnitDraftEntry> parent =
                                        updateIfRevision(
                                                parentId,
                                                parentRevision,
                                                parentJson,
                                                updatedBy,
                                                updatedAt);
                                if (parent.isEmpty()) {
                                    return Optional.<UnitDraftEntry>empty();
                                }
                                this.mongo.insert(document, COLLECTION);
                                return parent;
                            }));
        } catch (DuplicateKeyException ex) {
            // A parte nova já existia; a transação desfez a troca da parte de cima.
            return Optional.empty();
        }
    }

    @Override
    public StageRemoval removeStage(
            String unitKey,
            String stageKey,
            long stageRevision,
            List<String> activityKeys,
            long unitRevision,
            String unitJson,
            String updatedBy,
            Instant updatedAt) {
        String stageId = UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey);
        String unitId = UnitDraftEntry.id(unitKey, DraftKind.UNIT, unitKey);
        List<String> activityIds =
                activityKeys.stream()
                        .map(key -> UnitDraftEntry.id(unitKey, DraftKind.ACTIVITY, key))
                        .toList();
        try {
            return TransientTransactions.run(
                    "Remoção de Estágio do rascunho",
                    () ->
                            this.transaction.execute(status -> {
                                long stages =
                                        this.mongo
                                                .remove(
                                                        Query.query(
                                                                Criteria.where("_id")
                                                                        .is(stageId)
                                                                        .and("revision")
                                                                        .is(stageRevision)),
                                                        COLLECTION)
                                                .getDeletedCount();
                                if (stages == 0) {
                                    throw new Abort(Outcome.STAGE_CHANGED);
                                }
                                long activities =
                                        activityIds.isEmpty()
                                                ? 0
                                                : this.mongo
                                                        .remove(
                                                                Query.query(
                                                                        Criteria.where("_id")
                                                                                .in(activityIds)),
                                                                COLLECTION)
                                                        .getDeletedCount();
                                UnitDraftEntry unit =
                                        updateIfRevision(
                                                        unitId,
                                                        unitRevision,
                                                        unitJson,
                                                        updatedBy,
                                                        updatedAt)
                                                .orElseThrow(() -> new Abort(Outcome.UNIT_CHANGED));
                                return new StageRemoval(Outcome.REMOVED, activities, unit);
                            }));
        } catch (Abort abort) {
            // A exceção desfez a transação inteira: nada mudou.
            return new StageRemoval(abort.outcome, 0, null);
        }
    }

    @Override
    public ActivityRemoval removeActivity(
            String unitKey,
            String stageKey,
            String activityKey,
            long activityRevision,
            long stageRevision,
            String stageJson,
            String updatedBy,
            Instant updatedAt) {
        String activityId = UnitDraftEntry.id(unitKey, DraftKind.ACTIVITY, activityKey);
        String stageId = UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey);
        try {
            return TransientTransactions.run(
                    "Remoção de Atividade do rascunho",
                    () ->
                            this.transaction.execute(status -> {
                                long removed =
                                        this.mongo
                                                .remove(
                                                        Query.query(
                                                                Criteria.where("_id")
                                                                        .is(activityId)
                                                                        .and("revision")
                                                                        .is(activityRevision)),
                                                        COLLECTION)
                                                .getDeletedCount();
                                if (removed == 0) {
                                    throw new ActivityAbort(
                                            ActivityRemoval.Outcome.ACTIVITY_CHANGED);
                                }
                                UnitDraftEntry stage =
                                        updateIfRevision(
                                                        stageId,
                                                        stageRevision,
                                                        stageJson,
                                                        updatedBy,
                                                        updatedAt)
                                                .orElseThrow(() ->
                                                        new ActivityAbort(
                                                                ActivityRemoval.Outcome
                                                                        .STAGE_CHANGED));
                                return new ActivityRemoval(ActivityRemoval.Outcome.REMOVED, stage);
                            }));
        } catch (ActivityAbort abort) {
            // A exceção desfez a transação inteira: nada mudou.
            return new ActivityRemoval(abort.outcome, null);
        }
    }

    /** Desfaz a transação da remoção de Atividade quando uma revisão diverge. */
    private static final class ActivityAbort extends RuntimeException {

        private final transient ActivityRemoval.Outcome outcome;

        ActivityAbort(ActivityRemoval.Outcome outcome) {
            super(outcome.name(), null, false, false);
            this.outcome = outcome;
        }
    }

    /** Desfaz a transação da remoção quando uma revisão diverge. */
    private static final class Abort extends RuntimeException {

        private final transient Outcome outcome;

        Abort(Outcome outcome) {
            super(outcome.name(), null, false, false);
            this.outcome = outcome;
        }
    }

    private static Document toDocument(UnitDraftEntry entry) {
        Document document =
                new Document("_id", entry.id())
                        .append("unitKey", entry.unitKey())
                        .append("kind", entry.kind().name())
                        .append("key", entry.key())
                        .append("json", entry.json());
        if (entry.media() != null) {
            document.append("media", entry.media());
        }
        return document.append("revision", entry.revision())
                .append("updatedBy", entry.updatedBy())
                .append("updatedAt", Date.from(entry.updatedAt()));
    }

    private static UnitDraftEntry toEntry(Document document) {
        Date updatedAt = document.getDate("updatedAt");
        return new UnitDraftEntry(
                document.getString("unitKey"),
                DraftKind.valueOf(document.getString("kind")),
                document.getString("key"),
                document.getString("json"),
                document.getString("media"),
                ((Number) document.get("revision")).longValue(),
                document.getString("updatedBy"),
                (updatedAt == null) ? null : updatedAt.toInstant());
    }
}
