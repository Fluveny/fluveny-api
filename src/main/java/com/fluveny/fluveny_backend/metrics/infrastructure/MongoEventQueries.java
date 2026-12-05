package com.fluveny.fluveny_backend.metrics.infrastructure;

import com.fluveny.fluveny_backend.metrics.EventType;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@link EventQueries} sobre {@code events}: todo filtro começa por {@code type} e {@code
 * occurredAt}, o índice {@code type_occurredAt} ({@link MetricsIndexes}).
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

    private Document first(List<Document> pipeline) {
        return this.mongo.getCollection(MongoEventStore.COLLECTION).aggregate(pipeline).first();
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
