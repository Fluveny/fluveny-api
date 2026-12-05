package com.fluveny.fluveny_backend.metrics.infrastructure;

import com.fluveny.fluveny_backend.metrics.EventType;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@link EventQueries} sobre {@code events}: os filtros por período começam por {@code type} e
 * {@code occurredAt}, o índice {@code type_occurredAt}; os por Unidade (história 5.2), por {@code
 * type} e {@code unitKey}, o índice {@code type_unitKey}; o último início por Aluno, o {@code
 * type_metricsId_occurredAt} ({@link MetricsIndexes}).
 */
@Repository
class MongoEventQueries implements EventQueries {

    /** Tamanho dos lotes do {@code $in} por {@code metricsId}. */
    static final int BATCH = 1000;

    private final MongoTemplate mongo;

    MongoEventQueries(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public long count(EventType type, Instant from, Instant to, Map<String, Object> equals) {
        Document filter = range(type, from, to);
        equals.forEach(filter::append);
        return this.mongo.getCollection(MongoEventStore.COLLECTION).countDocuments(filter);
    }

    @Override
    public long countHaving(EventType type, Instant from, Instant to, String field) {
        return this.mongo
                .getCollection(MongoEventStore.COLLECTION)
                .countDocuments(range(type, from, to).append(field, new Document("$exists", true)));
    }

    @Override
    public long countDistinct(EventType type, Instant from, Instant to, String field) {
        List<Document> pipeline =
                List.of(
                        new Document(
                                "$match",
                                range(type, from, to).append(field, new Document("$exists", true))),
                        new Document("$group", new Document("_id", "$" + field)),
                        new Document("$count", "n"));
        Document result = first(pipeline);
        return (result == null) ? 0 : number(result.get("n"));
    }

    @Override
    public DaysPerStudent daysPerStudent(EventType type, Instant from, Instant to, ZoneId zone) {
        List<Document> pipeline =
                List.of(
                        new Document(
                                "$match",
                                range(type, from, to)
                                        .append("metricsId", new Document("$exists", true))),
                        new Document(
                                "$group",
                                new Document(
                                        "_id",
                                        new Document("m", "$metricsId")
                                                .append(
                                                        "d",
                                                        new Document(
                                                                "$dateToString",
                                                                new Document("format", "%Y-%m-%d")
                                                                        .append(
                                                                                "date",
                                                                                "$occurredAt")
                                                                        .append(
                                                                                "timezone",
                                                                                zone.getId()))))),
                        new Document(
                                "$group",
                                new Document("_id", "$_id.m")
                                        .append("days", new Document("$sum", 1))),
                        new Document(
                                "$group",
                                new Document("_id", null)
                                        .append("students", new Document("$sum", 1))
                                        .append("days", new Document("$sum", "$days"))));
        Document result = first(pipeline);
        return (result == null)
                ? new DaysPerStudent(0, 0)
                : new DaysPerStudent(number(result.get("students")), number(result.get("days")));
    }

    @Override
    public List<Occurrence> registrations(Instant from, Instant to) {
        List<Occurrence> registrations = new ArrayList<>();
        for (Document document :
                this.mongo
                        .getCollection(MongoEventStore.COLLECTION)
                        .find(range(EventType.STUDENT_REGISTERED, from, to))
                        .projection(new Document("metricsId", 1).append("occurredAt", 1))) {
            String metricsId = document.getString("metricsId");
            if (metricsId != null) {
                registrations.add(
                        new Occurrence(metricsId, document.getDate("occurredAt").toInstant()));
            }
        }
        return registrations;
    }

    @Override
    public Map<String, List<Instant>> occurrences(
            EventType type, Collection<String> metricsIds, Instant from, Instant to) {
        Map<String, List<Instant>> occurrences = new HashMap<>();
        List<String> ids = List.copyOf(metricsIds);
        for (int start = 0; start < ids.size(); start += BATCH) {
            List<String> batch = ids.subList(start, Math.min(ids.size(), start + BATCH));
            for (Document document :
                    this.mongo
                            .getCollection(MongoEventStore.COLLECTION)
                            .find(
                                    range(type, from, to)
                                            .append("metricsId", new Document("$in", batch)))
                            .projection(new Document("metricsId", 1).append("occurredAt", 1))) {
                occurrences
                        .computeIfAbsent(document.getString("metricsId"), k -> new ArrayList<>())
                        .add(document.getDate("occurredAt").toInstant());
            }
        }
        return occurrences;
    }

    @Override
    public Map<Integer, Long> histogram(EventType type, Instant from, Instant to, String field) {
        List<Document> pipeline =
                List.of(
                        new Document("$match", range(type, from, to)),
                        new Document(
                                "$group",
                                new Document("_id", "$" + field)
                                        .append("n", new Document("$sum", 1))));
        Map<Integer, Long> histogram = new TreeMap<>();
        for (Document document :
                this.mongo.getCollection(MongoEventStore.COLLECTION).aggregate(pipeline)) {
            if (document.get("_id") instanceof Number value) {
                histogram.merge(value.intValue(), number(document.get("n")), Long::sum);
            }
        }
        return histogram;
    }

    @Override
    public Map<String, Set<String>> startersByActivity(String unitKey) {
        List<Document> pipeline =
                List.of(
                        new Document("$match", unit(EventType.ACTIVITY_STARTED, unitKey)),
                        new Document(
                                "$group",
                                new Document("_id", "$activityKey")
                                        .append(
                                                "ids",
                                                new Document(
                                                        "$addToSet",
                                                        new Document(
                                                                "$ifNull",
                                                                Arrays.asList(
                                                                        "$metricsId", null))))));
        Map<String, Set<String>> starters = new TreeMap<>();
        for (Document document : aggregate(pipeline)) {
            if (!(document.get("_id") instanceof String activityKey)) {
                continue;
            }
            Set<String> ids = new HashSet<>();
            for (Object id : document.getList("ids", Object.class, List.of())) {
                if (id instanceof String metricsId) {
                    ids.add(metricsId);
                }
            }
            starters.put(activityKey, ids);
        }
        return starters;
    }

    @Override
    public Map<String, Completions> completionsByActivity(String unitKey) {
        Document first = new Document("$eq", List.of("$firstAttempt", true));
        Document graded =
                new Document(
                        "$and",
                        List.of(
                                first,
                                new Document("$eq", List.of("$outcome", "GRADED")),
                                new Document("$isNumber", "$resultPct")));
        List<Document> pipeline =
                List.of(
                        new Document(
                                "$match",
                                unit(EventType.ACTIVITY_COMPLETED, unitKey)
                                        .append("metricsId", new Document("$exists", true))),
                        new Document(
                                "$group",
                                new Document("_id", "$activityKey")
                                        .append(
                                                "activityType",
                                                new Document("$max", "$activityType"))
                                        .append("firsts", countIf(first))
                                        .append("graded", countIf(graded))
                                        .append(
                                                "resultPctSum",
                                                new Document(
                                                        "$sum",
                                                        new Document(
                                                                "$cond",
                                                                List.of(graded, "$resultPct", 0))))
                                        .append(
                                                "gradedBelow100",
                                                countIf(
                                                        new Document(
                                                                "$and",
                                                                List.of(
                                                                        graded,
                                                                        new Document(
                                                                                "$lt",
                                                                                List.of(
                                                                                        "$resultPct",
                                                                                        100))))))
                                        .append(
                                                "extraHelp",
                                                countIf(
                                                        new Document(
                                                                "$and",
                                                                List.of(
                                                                        first,
                                                                        new Document(
                                                                                "$eq",
                                                                                List.of(
                                                                                        "$extraHelp",
                                                                                        true))))))
                                        .append(
                                                "skipped",
                                                countIf(
                                                        new Document(
                                                                "$and",
                                                                List.of(
                                                                        first,
                                                                        new Document(
                                                                                "$eq",
                                                                                List.of(
                                                                                        "$outcome",
                                                                                        "SKIPPED"))))))));
        Map<String, Completions> completions = new TreeMap<>();
        for (Document document : aggregate(pipeline)) {
            if (document.get("_id") instanceof String activityKey) {
                completions.put(
                        activityKey,
                        new Completions(
                                document.getString("activityType"),
                                number(document.get("firsts")),
                                number(document.get("graded")),
                                number(document.get("resultPctSum")),
                                number(document.get("gradedBelow100")),
                                number(document.get("extraHelp")),
                                number(document.get("skipped"))));
            }
        }
        return completions;
    }

    @Override
    public Map<String, Start> lastStarts(Collection<String> metricsIds) {
        Map<String, Start> starts = new HashMap<>();
        for (List<String> batch : batches(metricsIds)) {
            List<Document> pipeline =
                    List.of(
                            new Document(
                                    "$match",
                                    new Document("type", EventType.ACTIVITY_STARTED.name())
                                            .append("metricsId", new Document("$in", batch))),
                            new Document("$sort", new Document("occurredAt", -1).append("_id", -1)),
                            new Document(
                                    "$group",
                                    new Document("_id", "$metricsId")
                                            .append("unitKey", new Document("$first", "$unitKey"))
                                            .append(
                                                    "activityKey",
                                                    new Document("$first", "$activityKey"))
                                            .append("at", new Document("$first", "$occurredAt"))));
            for (Document document : aggregate(pipeline)) {
                starts.put(
                        document.getString("_id"),
                        new Start(
                                document.getString("unitKey"),
                                document.getString("activityKey"),
                                document.getDate("at").toInstant()));
            }
        }
        return starts;
    }

    @Override
    public Map<String, Map<String, Instant>> lastCompletions(
            String unitKey, Collection<String> metricsIds) {
        Map<String, Map<String, Instant>> completions = new HashMap<>();
        for (List<String> batch : batches(metricsIds)) {
            List<Document> pipeline =
                    List.of(
                            new Document(
                                    "$match",
                                    unit(EventType.ACTIVITY_COMPLETED, unitKey)
                                            .append("metricsId", new Document("$in", batch))),
                            new Document(
                                    "$group",
                                    new Document(
                                                    "_id",
                                                    new Document("m", "$metricsId")
                                                            .append("a", "$activityKey"))
                                            .append("at", new Document("$max", "$occurredAt"))));
            for (Document document : aggregate(pipeline)) {
                Document id = document.get("_id", Document.class);
                completions
                        .computeIfAbsent(id.getString("m"), k -> new HashMap<>())
                        .put(id.getString("a"), document.getDate("at").toInstant());
            }
        }
        return completions;
    }

    private Document first(List<Document> pipeline) {
        return this.mongo.getCollection(MongoEventStore.COLLECTION).aggregate(pipeline).first();
    }

    private Iterable<Document> aggregate(List<Document> pipeline) {
        return this.mongo
                .getCollection(MongoEventStore.COLLECTION)
                .aggregate(pipeline)
                .allowDiskUse(true);
    }

    private static List<List<String>> batches(Collection<String> metricsIds) {
        List<String> ids = List.copyOf(metricsIds);
        List<List<String>> batches = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += BATCH) {
            batches.add(ids.subList(start, Math.min(ids.size(), start + BATCH)));
        }
        return batches;
    }

    private static Document unit(EventType type, String unitKey) {
        return new Document("type", type.name()).append("unitKey", unitKey);
    }

    private static Document countIf(Document condition) {
        return new Document("$sum", new Document("$cond", List.of(condition, 1, 0)));
    }

    private static Document range(EventType type, Instant from, Instant to) {
        return new Document("type", type.name())
                .append(
                        "occurredAt",
                        new Document("$gte", Date.from(from)).append("$lt", Date.from(to)));
    }

    private static long number(Object value) {
        return (value instanceof Number n) ? n.longValue() : 0;
    }
}
