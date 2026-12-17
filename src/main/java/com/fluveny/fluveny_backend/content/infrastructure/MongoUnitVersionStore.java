package com.fluveny.fluveny_backend.content.infrastructure;

import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.content.publication.VersionActor;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * {@code unit_versions}: {@code _id} é o hash, e o documento só é escrito na primeira gravação
 * ({@code $setOnInsert}). Nada aqui apaga nem reescreve uma versão (AD-4). A única escrita depois
 * dela é o registro de aprovação ({@code approval}, história 8.9), e só quando ele ainda não
 * existe.
 */
@Repository
class MongoUnitVersionStore implements UnitVersionStore {

    static final String COLLECTION = "unit_versions";

    static final String CREATED_BY = "createdBy";

    static final String APPROVAL = "approval";

    private final MongoTemplate mongo;

    MongoUnitVersionStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public boolean insertIfAbsent(UnitVersion version) {
        Update update =
                new Update()
                        .setOnInsert("unitKey", version.unitKey())
                        .setOnInsert("schemaVersion", version.schemaVersion())
                        .setOnInsert("order", version.order())
                        .setOnInsert("canonicalJson", version.canonicalJson())
                        .setOnInsert("createdAt", Date.from(version.createdAt()));
        if (version.createdBy() != null) {
            update.setOnInsert(CREATED_BY, actorDocument(version.createdBy()));
        }
        if (version.approval() != null) {
            update.setOnInsert(APPROVAL, approvalDocument(version.approval()));
        }
        try {
            UpdateResult result =
                    this.mongo.upsert(
                            Query.query(Criteria.where("_id").is(version.id())),
                            update,
                            COLLECTION);
            return result.getUpsertedId() != null;
        } catch (DuplicateKeyException ex) {
            // Duas publicações iguais ao mesmo tempo: a outra gravou primeiro.
            return false;
        }
    }

    @Override
    public Optional<UnitVersion> findById(String id) {
        return Optional.ofNullable(
                        this.mongo.findOne(
                                Query.query(Criteria.where("_id").is(id)),
                                Document.class,
                                COLLECTION))
                .map(MongoUnitVersionStore::toVersion);
    }

    @Override
    public boolean approveIfAbsent(String id, VersionApproval approval) {
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id").is(id).and(APPROVAL).exists(false)),
                                new Update().set(APPROVAL, approvalDocument(approval)),
                                COLLECTION)
                        .getModifiedCount()
                > 0;
    }

    @Override
    public List<UnitVersion> findAllById(Collection<String> ids) {
        return this.mongo
                .find(Query.query(Criteria.where("_id").in(ids)), Document.class, COLLECTION)
                .stream()
                .map(MongoUnitVersionStore::toVersion)
                .toList();
    }

    @Override
    public List<UnitVersion> findByUnit(String unitKey) {
        return this.mongo
                .find(
                        Query.query(Criteria.where("unitKey").is(unitKey)),
                        Document.class,
                        COLLECTION)
                .stream()
                .map(MongoUnitVersionStore::toVersion)
                .toList();
    }

    @Override
    public List<UnitVersionMeta> findAllMeta() {
        // A ordem inversa do índice unitKey_createdAt; o desempate pelo id fica na memória.
        Query query =
                new Query().with(Sort.by(Sort.Order.desc("unitKey"), Sort.Order.desc("createdAt")));
        query.fields().include("unitKey", "order", "createdAt");
        return this.mongo.find(query, Document.class, COLLECTION).stream()
                .map(MongoUnitVersionStore::toMeta)
                .filter(Objects::nonNull)
                .sorted(META_ORDER)
                .toList();
    }

    /**
     * Os metadados do documento; {@code null} (fica de fora da lista) sem id, {@code unitKey} ou
     * {@code order}, que um documento gravado pela publicação sempre tem. Sem {@code createdAt}, a
     * versão entra, por último na Unidade.
     */
    static UnitVersionMeta toMeta(Document document) {
        String id = document.getString("_id");
        String unitKey = document.getString("unitKey");
        Integer order = document.getInteger("order");
        if (id == null || unitKey == null || order == null) {
            return null;
        }
        return new UnitVersionMeta(id, unitKey, order, toInstant(document.getDate("createdAt")));
    }

    /**
     * Por Unidade; na Unidade, da mais recente para a mais antiga (sem {@code createdAt}, por
     * último), e o id no empate.
     */
    static final Comparator<UnitVersionMeta> META_ORDER =
            Comparator.comparing(UnitVersionMeta::unitKey)
                    .thenComparing(
                            UnitVersionMeta::createdAt,
                            Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
                    .thenComparing(UnitVersionMeta::id);

    private static UnitVersion toVersion(Document document) {
        return new UnitVersion(
                document.getString("_id"),
                document.getString("unitKey"),
                document.getInteger("schemaVersion"),
                document.getInteger("order"),
                document.getString("canonicalJson"),
                toInstant(document.getDate("createdAt")),
                toActor(document.get(CREATED_BY)),
                toApproval(document.get(APPROVAL)));
    }

    private static Document actorDocument(VersionActor actor) {
        return new Document("id", actor.id()).append("name", actor.name());
    }

    private static Document approvalDocument(VersionApproval approval) {
        return new Document("approvedBy", actorDocument(approval.approvedBy()))
                .append("approvedAt", Date.from(approval.approvedAt()));
    }

    /** O autor gravado; {@code null} sem ele, sem id ou com outro formato. */
    static VersionActor toActor(Object value) {
        if (!(value instanceof Document document) || !(document.get("id") instanceof String id)) {
            return null;
        }
        return new VersionActor(id, (document.get("name") instanceof String name) ? name : null);
    }

    /**
     * A aprovação gravada; {@code null} sem ela, incompleta ou com outro formato. O campo existente
     * e ilegível também volta {@code null}, mas nunca é tratado como ausente: o {@code
     * approveIfAbsent} só grava sem o campo, e quem lê trata {@code null} como não aprovada.
     */
    static VersionApproval toApproval(Object value) {
        if (!(value instanceof Document document)) {
            return null;
        }
        VersionActor approvedBy = toActor(document.get("approvedBy"));
        Instant approvedAt =
                (document.get("approvedAt") instanceof Date date) ? date.toInstant() : null;
        return (approvedBy == null || approvedAt == null)
                ? null
                : new VersionApproval(approvedBy, approvedAt);
    }

    static Instant toInstant(Date date) {
        return (date == null) ? null : date.toInstant();
    }
}
