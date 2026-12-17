package com.fluveny.fluveny_backend.account.infrastructure;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.ProfileChange;
import com.fluveny.fluveny_backend.account.PronounSet;
import com.fluveny.fluveny_backend.account.StudentAvatar;
import com.fluveny.fluveny_backend.account.StudentLikes;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * {@code users} no Mongo. O {@code email} e o {@code metricsId} têm índice único ({@link
 * AccountIndexes}). A {@link DuplicateKeyException} do e-mail repetido vira um {@code Optional}
 * vazio aqui mesmo: a mensagem do driver traz o e-mail e nunca vai para o log, o Sentry ou a
 * resposta. A data de nascimento fica como texto ISO ({@code yyyy-MM-dd}), sem fuso; o {@code
 * metricsId}, como texto. O {@code country} (história 2.6) só existe quando o Aluno informou; o
 * subdocumento {@code avatar} (história 3.2), só depois da primeira escolha, gravado campo a campo
 * ({@code $set avatar.<campo>}); o subdocumento {@code likes} (história 3.4), também, gravado item
 * a item ({@code $set likes.<itemKey>}, com {@code like} ou {@code dislike}).
 */
@Repository
class MongoUserStore implements UserStore {

    static final String COLLECTION = "users";

    /** Os papéis da equipe (história 4.3). */
    private static final List<String> STAFF_ROLES =
            List.of(Role.ADMIN.name(), Role.CONTENT_CREATOR.name());

    /**
     * O contador que só a guarda do último Administrador ativo escreve (história 4.3): o valor não
     * importa, só a escrita.
     */
    static final String ADMIN_GUARD = "adminGuard";

    /**
     * A marca de Aprovador de conteúdo (história 8.9, AD-12); a conta sem o campo não é Aprovadora.
     */
    static final String CONTENT_APPROVER = "contentApprover";

    private final MongoTemplate mongo;

    MongoUserStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<String> insert(User user) {
        ObjectId id = new ObjectId();
        Document document = toDocument(user).append("_id", id);
        try {
            this.mongo.insert(document, COLLECTION);
            return Optional.of(id.toHexString());
        } catch (DuplicateKeyException ex) {
            // Sem a exceção: a mensagem do driver traz o e-mail (dado pessoal).
            return Optional.empty();
        }
    }

    @Override
    public Optional<User> findById(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                        this.mongo.findById(new ObjectId(id), Document.class, COLLECTION))
                .map(MongoUserStore::toUser);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                        this.mongo.findOne(
                                Query.query(Criteria.where("email").is(email)),
                                Document.class,
                                COLLECTION))
                .map(MongoUserStore::toUser);
    }

    @Override
    public List<User> findByRole(Role role) {
        if (role == null) {
            return List.of();
        }
        return this.mongo
                .find(
                        Query.query(Criteria.where("role").is(role.name())),
                        Document.class,
                        COLLECTION)
                .stream()
                .map(MongoUserStore::toUser)
                .toList();
    }

    @Override
    public List<User> findStaff() {
        return this.mongo
                .find(
                        Query.query(Criteria.where("role").in(STAFF_ROLES)),
                        Document.class,
                        COLLECTION)
                .stream()
                .map(MongoUserStore::toUser)
                .toList();
    }

    @Override
    public long guardActiveAdmins() {
        return this.mongo
                .updateMulti(
                        Query.query(
                                Criteria.where("role")
                                        .is(Role.ADMIN.name())
                                        .and("status")
                                        .is(AccountStatus.ACTIVE.name())),
                        new Update().inc(ADMIN_GUARD, 1),
                        COLLECTION)
                .getModifiedCount();
    }

    @Override
    public boolean changeStaffStatus(String id, AccountStatus from, AccountStatus to) {
        if (id == null || !ObjectId.isValid(id) || from == null || to == null) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("role")
                                                .in(STAFF_ROLES)
                                                .and("status")
                                                .is(from.name())),
                                statusUpdate(to),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    /**
     * A troca de status; a desativação tira também a marca de Aprovador (história 8.9), na mesma
     * escrita: reativar nunca traz o privilégio de volta sozinho.
     */
    private static Update statusUpdate(AccountStatus to) {
        Update update = Update.update("status", to.name());
        if (to == AccountStatus.DEACTIVATED) {
            update.unset(CONTENT_APPROVER);
        }
        return update;
    }

    @Override
    public boolean setContentApprover(String id, boolean contentApprover) {
        if (id == null || !ObjectId.isValid(id)) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("role")
                                                .in(STAFF_ROLES)
                                                .and("status")
                                                .in(
                                                        AccountStatus.ACTIVE.name(),
                                                        AccountStatus.INVITED.name())),
                                Update.update(CONTENT_APPROVER, contentApprover),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public boolean activateInvited(
            String id, String email, String passwordHash, Instant verifiedAt) {
        if (id == null || !ObjectId.isValid(id) || email == null) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("email")
                                                .is(email)
                                                .and("status")
                                                .is(AccountStatus.INVITED.name())),
                                new Update()
                                        .set("passwordHash", passwordHash)
                                        .set("status", AccountStatus.ACTIVE.name())
                                        .set("emailVerifiedAt", Date.from(verifiedAt)),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public boolean markEmailVerified(String id, String email, Instant verifiedAt) {
        if (id == null || !ObjectId.isValid(id)) {
            return false;
        }
        Criteria sameEmail = Criteria.where("_id").is(new ObjectId(id)).and("email").is(email);
        this.mongo.updateFirst(
                Query.query(
                        Criteria.where("_id")
                                .is(new ObjectId(id))
                                .and("email")
                                .is(email)
                                .and("emailVerifiedAt")
                                .is(null)),
                Update.update("emailVerifiedAt", Date.from(verifiedAt)),
                COLLECTION);
        return this.mongo.exists(
                Query.query(sameEmail.and("emailVerifiedAt").ne(null)), COLLECTION);
    }

    @Override
    public boolean updatePasswordHash(String id, String email, String passwordHash) {
        if (id == null || !ObjectId.isValid(id) || email == null) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("email")
                                                .is(email)
                                                .and("status")
                                                .is(AccountStatus.ACTIVE.name())
                                                .and("emailVerifiedAt")
                                                .ne(null)),
                                Update.update("passwordHash", passwordHash),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public boolean updateProfile(String id, ProfileChange change) {
        if (id == null || !ObjectId.isValid(id) || change == null || change.isEmpty()) {
            return false;
        }
        Update update = new Update();
        if (change.name() != null) {
            if (change.name().value() == null) {
                update.unset("name");
            } else {
                update.set("name", change.name().value());
            }
        }
        if (change.country() != null) {
            if (change.country().value() == null) {
                update.unset("country");
            } else {
                update.set("country", change.country().value());
            }
        }
        if (change.pronounSet() != null) {
            update.set("pronounSet", name(change.pronounSet().value()));
        }
        StudentAvatar avatar = change.avatar();
        if (avatar != null) {
            setAvatarField(update, "skinTone", avatar.skinTone());
            setAvatarField(update, "height", avatar.height());
            setAvatarField(update, "hair", avatar.hair());
            setAvatarField(update, "eyes", avatar.eyes());
        }
        StudentLikes likes = change.likes();
        if (likes != null) {
            // O itemKey já foi conferido (sem ponto nem $) pelo StudentProfiles.
            likes.items()
                    .forEach((itemKey, preference) ->
                            update.set("likes." + itemKey, preference.value()));
        }
        Query activeStudent =
                Query.query(
                        Criteria.where("_id")
                                .is(new ObjectId(id))
                                .and("status")
                                .is(AccountStatus.ACTIVE.name())
                                .and("role")
                                .is(Role.STUDENT.name()));
        return this.mongo.updateFirst(activeStudent, update, COLLECTION).getMatchedCount() > 0;
    }

    @Override
    public boolean replacePasswordHash(String id, String currentHash, String newHash) {
        if (id == null || !ObjectId.isValid(id) || currentHash == null) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("status")
                                                .is(AccountStatus.ACTIVE.name())
                                                .and("passwordHash")
                                                .is(currentHash)),
                                Update.update("passwordHash", newHash),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public boolean setPendingEmail(String id, String pendingEmail) {
        if (id == null || !ObjectId.isValid(id)) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("status")
                                                .is(AccountStatus.ACTIVE.name())),
                                Update.update("pendingEmail", pendingEmail),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public PromotionResult promotePendingEmail(String id, String pendingEmail, Instant verifiedAt) {
        if (id == null || !ObjectId.isValid(id) || pendingEmail == null) {
            return PromotionResult.NOT_PENDING;
        }
        try {
            long matched =
                    this.mongo
                            .updateFirst(
                                    Query.query(
                                            Criteria.where("_id")
                                                    .is(new ObjectId(id))
                                                    .and("pendingEmail")
                                                    .is(pendingEmail)
                                                    .and("status")
                                                    .is(AccountStatus.ACTIVE.name())),
                                    new Update()
                                            .set("email", pendingEmail)
                                            .set("pendingEmail", null)
                                            .set("emailVerifiedAt", Date.from(verifiedAt)),
                                    COLLECTION)
                            .getMatchedCount();
            return (matched > 0) ? PromotionResult.PROMOTED : PromotionResult.NOT_PENDING;
        } catch (DuplicateKeyException ex) {
            // Sem a exceção: a mensagem do driver traz o e-mail (dado pessoal).
            return PromotionResult.TAKEN;
        }
    }

    @Override
    public void clearPendingEmail(String id, String pendingEmail) {
        if (id == null || !ObjectId.isValid(id) || pendingEmail == null) {
            return;
        }
        this.mongo.updateFirst(
                Query.query(
                        Criteria.where("_id")
                                .is(new ObjectId(id))
                                .and("pendingEmail")
                                .is(pendingEmail)),
                Update.update("pendingEmail", null),
                COLLECTION);
    }

    @Override
    public boolean markDeletionRequested(String id, Instant requestedAt) {
        if (id == null || !ObjectId.isValid(id)) {
            return false;
        }
        return this.mongo
                        .updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(new ObjectId(id))
                                                .and("deletionRequestedAt")
                                                .is(null)
                                                .and("status")
                                                .is(AccountStatus.ACTIVE.name())
                                                .and("role")
                                                .is(Role.STUDENT.name())),
                                Update.update("deletionRequestedAt", Date.from(requestedAt)),
                                COLLECTION)
                        .getMatchedCount()
                > 0;
    }

    @Override
    public void delete(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            return;
        }
        this.mongo.remove(Query.query(Criteria.where("_id").is(new ObjectId(id))), COLLECTION);
    }

    @Override
    public void upsertByEmail(User user) {
        Update update =
                new Update()
                        .set("passwordHash", user.passwordHash())
                        .set("birthDate", isoDate(user.birthDate()))
                        .set("role", user.role().name())
                        .set("status", user.status().name())
                        .set("name", user.name())
                        .set("pronounSet", name(user.pronounSet()))
                        .set("termsVersion", user.termsVersion())
                        .set("privacyVersion", user.privacyVersion())
                        .set("emailVerifiedAt", date(user.emailVerifiedAt()))
                        .set("pendingEmail", null)
                        .setOnInsert("metricsId", user.metricsId().toString())
                        .setOnInsert("termsAcceptedAt", date(user.termsAcceptedAt()))
                        .setOnInsert("createdAt", date(user.createdAt()))
                        .setOnInsert("deletionRequestedAt", null);
        // A marca só nasce com a conta: o carregador não desfaz a escolha do Administrador.
        if (user.contentApprover()) {
            update.setOnInsert(CONTENT_APPROVER, true);
        }
        if (user.country() == null) {
            update.unset("country");
        } else {
            update.set("country", user.country());
        }
        this.mongo.upsert(
                Query.query(Criteria.where("email").is(user.email())), update, COLLECTION);
    }

    private static Document toDocument(User user) {
        Document document =
                new Document("email", user.email())
                        .append("passwordHash", user.passwordHash())
                        .append("birthDate", isoDate(user.birthDate()))
                        .append("role", user.role().name())
                        .append("status", user.status().name())
                        .append("metricsId", user.metricsId().toString())
                        .append("name", user.name())
                        .append("pronounSet", name(user.pronounSet()))
                        .append("termsVersion", user.termsVersion())
                        .append("privacyVersion", user.privacyVersion())
                        .append("termsAcceptedAt", date(user.termsAcceptedAt()))
                        .append("createdAt", date(user.createdAt()))
                        .append("emailVerifiedAt", date(user.emailVerifiedAt()))
                        .append("pendingEmail", user.pendingEmail())
                        .append("deletionRequestedAt", date(user.deletionRequestedAt()));
        if (user.country() != null) {
            document.append("country", user.country());
        }
        if (user.contentApprover()) {
            document.append(CONTENT_APPROVER, true);
        }
        return document;
    }

    private static User toUser(Document document) {
        String pronounSet = document.getString("pronounSet");
        String birthDate = document.getString("birthDate");
        return new User(
                document.getObjectId("_id").toHexString(),
                document.getString("email"),
                document.getString("passwordHash"),
                (birthDate == null) ? null : LocalDate.parse(birthDate),
                Role.valueOf(document.getString("role")),
                AccountStatus.valueOf(document.getString("status")),
                UUID.fromString(document.getString("metricsId")),
                document.getString("name"),
                (pronounSet == null) ? null : PronounSet.valueOf(pronounSet),
                document.getString("termsVersion"),
                document.getString("privacyVersion"),
                instant(document.getDate("termsAcceptedAt")),
                instant(document.getDate("createdAt")),
                instant(document.getDate("emailVerifiedAt")),
                document.getString("pendingEmail"),
                instant(document.getDate("deletionRequestedAt")),
                document.getString("country"),
                avatar(document.get("avatar", Document.class)),
                likes(document.get("likes", Document.class)),
                Boolean.TRUE.equals(document.getBoolean(CONTENT_APPROVER)));
    }

    /** Os gostos gravados; valor fora de {@code like} e {@code dislike} fica de fora. */
    private static StudentLikes likes(Document document) {
        if (document == null) {
            return null;
        }
        Map<String, StudentLikes.Preference> items = new LinkedHashMap<>();
        document.forEach((itemKey, value) -> {
            StudentLikes.Preference preference =
                    (value instanceof String text) ? StudentLikes.Preference.fromValue(text) : null;
            if (preference != null) {
                items.put(itemKey, preference);
            }
        });
        return items.isEmpty() ? null : new StudentLikes(items);
    }

    /** O campo do avatar com valor vai por cima; o nulo não muda (merge por campo). */
    private static void setAvatarField(Update update, String field, String value) {
        if (value != null) {
            update.set("avatar." + field, value);
        }
    }

    private static StudentAvatar avatar(Document document) {
        if (document == null) {
            return null;
        }
        StudentAvatar avatar =
                new StudentAvatar(
                        document.getString("skinTone"),
                        document.getString("height"),
                        document.getString("hair"),
                        document.getString("eyes"));
        return avatar.isEmpty() ? null : avatar;
    }

    private static String name(Enum<?> value) {
        return (value == null) ? null : value.name();
    }

    /** A data de nascimento em ISO; nula na conta da equipe (história 4.1). */
    private static String isoDate(LocalDate date) {
        return (date == null) ? null : date.toString();
    }

    private static Date date(Instant instant) {
        return (instant == null) ? null : Date.from(instant);
    }

    private static Instant instant(Date date) {
        return (date == null) ? null : date.toInstant();
    }
}
