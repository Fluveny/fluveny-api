package com.fluveny.fluveny_backend.content.publication;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.content.projection.StudentViewProjector;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * A mídia remota na visão do aluno (história 8.6): o Estágio traz {@code media} só com as imagens
 * {@code remote} que as Atividades dele usam, e a estrutura da Unidade leva as imagens {@code
 * remote} para a visão dos Badges. As {@code bundled} nunca aparecem.
 */
class PublishedUnitsMediaTest {

    private static final String FLAG_URL =
            "https://media.example.com/media/unit-1/flag-brazil-0123456789ab.png";

    private static final String BADGE_URL =
            "https://media.example.com/media/unit-1/badge-campus-explorer-0123456789ab.png";

    private static final ContentSchemas SCHEMAS = ContentSchemas.loadClasspath();

    private static ObjectNode bundle() throws Exception {
        Path root =
                Path.of(
                        PublishedUnitsMediaTest.class
                                .getResource("/content-fixtures/valid")
                                .toURI());
        ObjectNode bundle =
                UnitBundle.fromDirectory(root.resolve("units/unit-1"), root.resolve("media.json"));
        ObjectNode media = (ObjectNode) bundle.get("media");
        media.putObject("flag-brazil")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", FLAG_URL)
                .put("alt", "The flag of Brazil.");
        media.putObject("badge-campus-explorer")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", BADGE_URL);
        return bundle;
    }

    private static PublishedUnits published(ObjectNode bundle) {
        assertThat(new ContentValidator(SCHEMAS).validateBundle("unit-1", bundle)).isEmpty();
        String canonical = CanonicalJson.of(bundle);
        UnitVersion version =
                new UnitVersion(
                        CanonicalJson.sha256Id(canonical),
                        "unit-1",
                        1,
                        1,
                        canonical,
                        Instant.now());
        UnitVersionStore versions =
                new UnitVersionStore() {
                    @Override
                    public boolean insertIfAbsent(UnitVersion v) {
                        return false;
                    }

                    @Override
                    public boolean approveIfAbsent(String id, VersionApproval approval) {
                        return false;
                    }

                    @Override
                    public Optional<UnitVersion> findById(String id) {
                        return Optional.of(version).filter(v -> v.id().equals(id));
                    }

                    @Override
                    public List<UnitVersion> findAllById(Collection<String> ids) {
                        return ids.contains(version.id()) ? List.of(version) : List.of();
                    }

                    @Override
                    public List<UnitVersion> findByUnit(String unitKey) {
                        return List.of(version);
                    }

                    @Override
                    public List<UnitVersionMeta> findAllMeta() {
                        return List.of();
                    }
                };
        UnitPointer pointer = new UnitPointer("unit-1", version.id(), Instant.now());
        UnitPointerStore pointers =
                new UnitPointerStore() {
                    @Override
                    public void move(String unitKey, String versionId, Instant now) {}

                    @Override
                    public Optional<UnitPointer> findById(String unitKey) {
                        return Optional.of(pointer).filter(p -> p.unitKey().equals(unitKey));
                    }

                    @Override
                    public List<UnitPointer> findAll() {
                        return List.of(pointer);
                    }
                };
        return new PublishedUnits(versions, pointers, new StudentViewProjector(SCHEMAS));
    }

    @Test
    void theStageWithTheRemoteOptionCarriesItsUrlAndNoBundledImage() throws Exception {
        PublishedUnits units = published(bundle());
        StudentViews.Stage stage = units.stage("unit-1", "s2-where-from", true);
        // flag-japan é bundled: o App resolve pelo registro local.
        assertThat(stage.media())
                .containsExactly(Map.entry("flag-brazil", new RemoteMedia(FLAG_URL)));
        // O Estágio sem imagem não traz nenhuma, nem a arte do Badge da Unidade.
        assertThat(units.stage("unit-1", "s1-meet-alex", true).media()).isEmpty();
    }

    @Test
    void theStructureCarriesTheRemoteImagesForTheBadges() throws Exception {
        UnitStructure unit = published(bundle()).structures().getFirst();
        assertThat(unit.remoteMedia())
                .containsOnly(
                        Map.entry("flag-brazil", new RemoteMedia(FLAG_URL)),
                        Map.entry("badge-campus-explorer", new RemoteMedia(BADGE_URL)));
        assertThat(
                        RemoteMedia.pick(
                                unit.badges().stream().map(UnitStructure.Badge::mediaKey).toList(),
                                unit.remoteMedia()))
                .containsExactly(Map.entry("badge-campus-explorer", new RemoteMedia(BADGE_URL)));
    }

    @Test
    void aBundledOnlyUnitHasNoRemoteMedia() throws Exception {
        Path root =
                Path.of(
                        PublishedUnitsMediaTest.class
                                .getResource("/content-fixtures/valid")
                                .toURI());
        PublishedUnits units =
                published(
                        UnitBundle.fromDirectory(
                                root.resolve("units/unit-1"), root.resolve("media.json")));
        assertThat(units.stage("unit-1", "s2-where-from", true).media()).isEmpty();
        assertThat(units.structures().getFirst().remoteMedia()).isEmpty();
    }
}
