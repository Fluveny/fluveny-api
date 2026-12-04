package com.fluveny.fluveny_backend.content.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;
import org.bson.Document;
import org.junit.jupiter.api.Test;

/** A lista de metadados da prévia (história 4.4) com documentos incompletos, sem Mongo. */
class MongoUnitVersionStoreMetaTest {

    private static final Instant AT = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void documentWithoutOrderOrUnitKeyIsLeftOut() {
        assertThat(
                        MongoUnitVersionStore.toMeta(
                                new Document("_id", "sha256:a").append("unitKey", "unit-1")))
                .isNull();
        assertThat(MongoUnitVersionStore.toMeta(new Document("_id", "sha256:a").append("order", 1)))
                .isNull();
    }

    @Test
    void documentWithoutCreatedAtIsKept() {
        assertThat(
                        MongoUnitVersionStore.toMeta(
                                new Document("_id", "sha256:a")
                                        .append("unitKey", "unit-1")
                                        .append("order", 1)))
                .isEqualTo(new UnitVersionMeta("sha256:a", "unit-1", 1, null));
        assertThat(
                        MongoUnitVersionStore.toMeta(
                                new Document("_id", "sha256:b")
                                        .append("unitKey", "unit-1")
                                        .append("order", 1)
                                        .append("createdAt", Date.from(AT))))
                .isEqualTo(new UnitVersionMeta("sha256:b", "unit-1", 1, AT));
    }

    @Test
    void createdAtNullGoesLastInTheUnit() {
        UnitVersionMeta undated = new UnitVersionMeta("sha256:a", "unit-1", 1, null);
        UnitVersionMeta older = new UnitVersionMeta("sha256:c", "unit-1", 1, AT);
        UnitVersionMeta newer = new UnitVersionMeta("sha256:b", "unit-1", 1, AT.plusSeconds(60));
        UnitVersionMeta other = new UnitVersionMeta("sha256:d", "unit-0", 1, null);
        List<UnitVersionMeta> sorted =
                Stream.of(undated, older, other, newer)
                        .sorted(MongoUnitVersionStore.META_ORDER)
                        .toList();
        assertThat(sorted).containsExactly(other, newer, older, undated);
    }
}
