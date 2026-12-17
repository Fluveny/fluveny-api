package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.ActivityRemoval;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.StageRemoval;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.content.infrastructure.ContentIndexes;
import com.fluveny.fluveny_backend.content.publication.CanonicalJson;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.content.publication.VersionActor;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O rascunho de Unidade contra o Mongo 8 em replica set (histórias 8.1 a 8.3): a matriz de I/O da
 * spec inteira, o hash do rascunho remontado igual ao da publicação, a gravação concorrente com a
 * mesma revisão (uma passa, a outra recebe {@code 409 DRAFT_CONFLICT}), as transações de criar e
 * remover Estágio e de criar, reordenar e remover Atividade, o rollback das remoções com revisão
 * velha, as criações concorrentes de Estágio e de Atividade (as duas entram) e a chave de uma
 * versão publicada que nunca volta.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({LocalMongoContainer.class, ContentDraftIT.Suffixes.class})
@TestPropertySource(
        properties = {
            "fluveny.content.drafts-enabled=true",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.app.min-version=0.3.0",
            "fluveny.media.storage=local",
            "fluveny.media.public-base-url=https://media.example.com"
        })
class ContentDraftIT {

    static final String TOKEN = UUID.randomUUID().toString();

    private static final String IMPORT = "/api/v1/admin/content/units/unit-1/draft";

    private static final String DRAFT = "/api/v1/admin/content/drafts/unit-1";

    private static final String STAGE_FILE = "units/unit-1/stages/s1-meet-alex.json";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Path MEDIA_DIR = mediaDir();

    private static Path mediaDir() {
        try {
            return Files.createTempDirectory("fluveny-media-it");
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    @DynamicPropertySource
    static void tokenHash(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
        registry.add("fluveny.media.local-dir", MEDIA_DIR::toString);
    }

    @Autowired private MockMvc mvc;

    @Autowired private MongoTemplate mongo;

    @Autowired private ContentIndexes indexes;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    @Autowired private UnitDrafts drafts;

    @Autowired private PublishUnitVersion publisher;

    @Autowired private UnitDraftStore store;

    @Autowired private DraftRoutesTest.ScriptedSuffixes suffixes;

    @TestConfiguration(proxyBeanMethods = false)
    static class Suffixes {

        @Bean
        @Primary
        DraftRoutesTest.ScriptedSuffixes scriptedSuffixes() {
            return new DraftRoutesTest.ScriptedSuffixes();
        }
    }

    @BeforeEach
    void clean() {
        this.suffixes.reset();
        for (String collection :
                List.of("unit_drafts", "unit_versions", "unit_pointers", "users", "sessions")) {
            this.mongo.remove(new Query(), collection);
        }
        this.indexes.ensure();
    }

    static ObjectNode fixture(String name) throws Exception {
        Path root = Path.of(ContentDraftIT.class.getResource("/content-fixtures/" + name).toURI());
        return UnitBundle.fromDirectory(root.resolve("units/unit-1"), root.resolve("media.json"));
    }

    private ResultActions importDraft(JsonNode bundle) throws Exception {
        return this.mvc.perform(
                post(IMPORT)
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bundle.toString()));
    }

    /** Uma conta com o papel, e o id e a sessão dela. */
    private String[] account(Role role) {
        boolean student = role == Role.STUDENT;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String id =
                this.users
                        .insert(
                                new User(
                                        null,
                                        role.name().toLowerCase()
                                                + "."
                                                + UUID.randomUUID()
                                                + "@example.com",
                                        "hash",
                                        student ? LocalDate.of(1995, 5, 20) : null,
                                        role,
                                        AccountStatus.ACTIVE,
                                        UUID.randomUUID(),
                                        "Letras",
                                        null,
                                        student ? "0.1" : null,
                                        student ? "0.2" : null,
                                        student ? now : null,
                                        now,
                                        now,
                                        null,
                                        null))
                        .orElseThrow();
        return new String[] {id, this.sessions.create(id, role).token()};
    }

    private ResultActions read(String path, String token) throws Exception {
        return this.mvc.perform(
                get(path)
                        .cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web"));
    }

    private ResultActions save(String activityKey, long revision, JsonNode activity, String token)
            throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", revision);
        body.set("activity", activity);
        return this.mvc.perform(
                put(DRAFT + "/activities/" + activityKey)
                        .cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()));
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return MAPPER.readTree(
                result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** A Atividade da posição na fixture válida. */
    private static ObjectNode activity(int index) throws Exception {
        return (ObjectNode)
                fixture("valid").get("stages").get(0).get("activities").get(index).deepCopy();
    }

    private long count(String kind) {
        return this.mongo.getCollection("unit_drafts").countDocuments(new Document("kind", kind));
    }

    // --- gerar, aprovar e publicar (história 8.9) ---

    @Autowired private UnitVersionStore versionStore;

    private String generate(String token) throws Exception {
        String draftToken =
                json(read(DRAFT, token).andExpect(status().isOk()))
                        .at("/data/draftToken")
                        .asString();
        ObjectNode body = MAPPER.createObjectNode();
        body.put("draftRevision", 1);
        body.put("draftToken", draftToken);
        return json(this.mvc
                        .perform(
                                post(DRAFT + "/versions")
                                        .cookie(new Cookie("fluveny_session", token))
                                        .header("X-Fluveny-Client", "web")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body.toString()))
                        .andExpect(status().isCreated()))
                .at("/data/versionId")
                .asString();
    }

    private ResultActions importVersion(String canonicalJson, String versionId) throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("canonicalJson", canonicalJson);
        body.put("versionId", versionId);
        ObjectNode approval = body.putObject("approval");
        approval.putObject("approvedBy").put("id", "approver-1").put("name", "Letras");
        approval.put("approvedAt", "2026-12-01T10:00:00.123Z");
        return this.mvc.perform(
                post("/api/v1/admin/content/units/unit-1/versions/import")
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()));
    }

    /** A importação contra o Mongo: a versão gravada leva a aprovação da entrada. */
    @Test
    void theImportStoresTheApprovalFromTheInput() throws Exception {
        String canonical = CanonicalJson.of(fixture("valid"));
        String versionId = CanonicalJson.sha256Id(canonical);
        importVersion(canonical, versionId).andExpect(status().isNoContent());

        Document stored = this.mongo.findById(versionId, Document.class, "unit_versions");
        Document approval = stored.get("approval", Document.class);
        assertThat(approval.get("approvedBy", Document.class).getString("id"))
                .isEqualTo("approver-1");
        assertThat(approval.get("approvedBy", Document.class).getString("name"))
                .isEqualTo("Letras");
        assertThat(approval.getDate("approvedAt").toInstant())
                .isEqualTo(Instant.parse("2026-12-01T10:00:00.123Z"));
        assertThat(stored.getString("canonicalJson")).isEqualTo(canonical);
        Document pointer = this.mongo.findById("unit-1", Document.class, "unit_pointers");
        assertThat(pointer.getString("publishedVersionId")).isEqualTo(versionId);
    }

    /** Uma aprovação gravada que não se lê nunca vale como ausente nem como aprovada. */
    @Test
    void anUnreadableStoredApprovalIsNeverApproved() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] approver = account(Role.CONTENT_CREATOR);
        this.mongo
                .getCollection("users")
                .updateOne(
                        new Document("_id", new org.bson.types.ObjectId(approver[0])),
                        new Document("$set", new Document("contentApprover", true)));
        String versionId = generate(approver[1]);
        this.mongo
                .getCollection("unit_versions")
                .updateOne(
                        new Document("_id", versionId),
                        new Document("$set", new Document("approval", new Document("x", 1))));
        String canonical =
                this.mongo
                        .findById(versionId, Document.class, "unit_versions")
                        .getString("canonicalJson");

        this.mvc
                .perform(
                        post(DRAFT + "/versions/" + versionId + "/approve")
                                .cookie(new Cookie("fluveny_session", approver[1]))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isInternalServerError());
        this.mvc
                .perform(
                        post(DRAFT + "/versions/" + versionId + "/publish")
                                .cookie(new Cookie("fluveny_session", approver[1]))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_APPROVED"));
        this.mvc
                .perform(
                        get("/api/v1/admin/content/units/unit-1/versions/" + versionId + "/export")
                                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_APPROVED"));
        importVersion(canonical, versionId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_APPROVED"));
        assertThat(this.mongo.findById("unit-1", Document.class, "unit_pointers")).isNull();
    }

    /**
     * A aprovação é append-only no documento da versão: o JSON canônico e o hash não mudam, a
     * segunda aprovação não troca a primeira, e o ponteiro só se move para a versão aprovada.
     */
    @Test
    void theApprovalIsAppendOnlyAndNeverChangesTheCanonicalJson() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] creator = account(Role.CONTENT_CREATOR);
        assertThat(this.users.setContentApprover(creator[0], true)).isTrue();
        String versionId = generate(creator[1]);
        Document before = this.mongo.findById(versionId, Document.class, "unit_versions");
        assertThat(before.get("createdBy", Document.class).getString("id")).isEqualTo(creator[0]);
        assertThat(before.containsKey("approval")).isFalse();
        // O hash da versão gerada do rascunho é o da publicação do mesmo pacote (1.7).
        assertThat(versionId).isEqualTo(CanonicalJson.sha256Id(CanonicalJson.of(fixture("valid"))));

        this.mvc
                .perform(
                        post(DRAFT + "/versions/" + versionId + "/publish")
                                .cookie(new Cookie("fluveny_session", creator[1]))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_APPROVED"));
        assertThat(this.mongo.findById("unit-1", Document.class, "unit_pointers")).isNull();

        this.mvc
                .perform(
                        post(DRAFT + "/versions/" + versionId + "/approve")
                                .cookie(new Cookie("fluveny_session", creator[1]))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedBy.id").value(creator[0]))
                .andExpect(jsonPath("$.data.approvedBy.name").value("Letras"));
        Document after = this.mongo.findById(versionId, Document.class, "unit_versions");
        assertThat(after.getString("canonicalJson")).isEqualTo(before.getString("canonicalJson"));
        assertThat(after.getDate("createdAt")).isEqualTo(before.getDate("createdAt"));
        assertThat(after.get("createdBy")).isEqualTo(before.get("createdBy"));
        assertThat(CanonicalJson.sha256Id(after.getString("canonicalJson"))).isEqualTo(versionId);
        Document approval = after.get("approval", Document.class);
        assertThat(approval).isNotNull();

        // A escrita condicional nunca troca a aprovação gravada.
        assertThat(
                        this.versionStore.approveIfAbsent(
                                versionId,
                                new VersionApproval(
                                        new VersionActor("outra", "Outra"), Instant.now())))
                .isFalse();
        assertThat(this.mongo.findById(versionId, Document.class, "unit_versions").get("approval"))
                .isEqualTo(approval);
        assertThat(this.versionStore.findById(versionId).orElseThrow().approval().approvedBy().id())
                .isEqualTo(creator[0]);

        this.mvc
                .perform(
                        post(DRAFT + "/versions/" + versionId + "/publish")
                                .cookie(new Cookie("fluveny_session", creator[1]))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isNoContent());
        assertThat(
                        this.mongo
                                .findById("unit-1", Document.class, "unit_pointers")
                                .getString("publishedVersionId"))
                .isEqualTo(versionId);
    }

    /** Duas aprovações ao mesmo tempo: uma grava, e as duas respondem a mesma aprovação. */
    @Test
    void concurrentApprovalsKeepOneRecord() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] creator = account(Role.CONTENT_CREATOR);
        String versionId = generate(creator[1]);
        List<Boolean> results =
                java.util.stream.IntStream.range(0, 8)
                        .parallel()
                        .mapToObj(i ->
                                this.versionStore.approveIfAbsent(
                                        versionId,
                                        new VersionApproval(
                                                new VersionActor("a" + i, null),
                                                Instant.now().truncatedTo(ChronoUnit.MILLIS))))
                        .toList();
        assertThat(results).containsOnlyOnce(true);
    }

    // --- imagem remota (história 8.6) ---

    @Test
    void anUploadedImageUsedByAChoiceReachesTheStudentWithItsUrl() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        byte[] png = DraftRoutesTest.png(800, 600);
        JsonNode uploaded =
                json(
                        this.mvc
                                .perform(
                                        multipart(DRAFT + "/media")
                                                .file(
                                                        new MockMultipartFile(
                                                                "file",
                                                                "cat.png",
                                                                "image/png",
                                                                png))
                                                .param("revision", "1")
                                                .param("alt", "A cat.")
                                                .cookie(new Cookie("fluveny_session", token))
                                                .header("X-Fluveny-Client", "web"))
                                .andExpect(status().isCreated()));
        String mediaKey = uploaded.at("/data/mediaKey").asString();
        String url = uploaded.at("/data/catalog/" + mediaKey + "/url").asString();
        assertThat(url).startsWith("https://media.example.com/media/unit-1/" + mediaKey + "-");
        String objectKey = url.substring("https://media.example.com/".length());
        // A imagem regravada, sem metadados: decodifica com o mesmo tamanho.
        assertThat(javax.imageio.ImageIO.read(MEDIA_DIR.resolve(objectKey).toFile()).getWidth())
                .isEqualTo(800);
        Document unit = this.mongo.findById("unit-1:unit:unit-1", Document.class, "unit_drafts");
        assertThat(((Number) unit.get("revision")).longValue()).isEqualTo(2);

        ObjectNode flags =
                (ObjectNode)
                        fixture("valid").get("stages").get(1).get("activities").get(0).deepCopy();
        ((ObjectNode) flags.get("items").get(0).get("options").get(0)).put("mediaKey", mediaKey);
        save("s2-flags", 1, flags, token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.problems").isEmpty());
        this.publisher.publish("unit-1", this.drafts.bundle("unit-1"), true, TypeCheck.SKIP);

        String student = account(Role.STUDENT)[1];
        this.mvc
                .perform(
                        get("/api/v1/units/unit-1/stages/s2-where-from")
                                .header("Authorization", "Bearer " + student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.media['" + mediaKey + "'].url").value(url))
                .andExpect(jsonPath("$.data.media['flag-japan']").doesNotExist());
    }

    /**
     * A troca condicional do catálogo (história 8.6): com revisão velha ou num {@code _id} que não
     * é parte Unidade, nada é gravado.
     */
    @Test
    void theCatalogUpdateNeedsTheRevisionAndTheUnitPart() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Document unitBefore =
                this.mongo.findById("unit-1:unit:unit-1", Document.class, "unit_drafts");
        Document stageBefore =
                this.mongo.findById("unit-1:stage:s1-meet-alex", Document.class, "unit_drafts");

        assertThat(this.store.updateMediaIfRevision("unit-1:unit:unit-1", 7, "{}", "x", now))
                .isEmpty();
        assertThat(this.store.updateMediaIfRevision("unit-1:stage:s1-meet-alex", 1, "{}", "x", now))
                .isEmpty();

        assertThat(this.mongo.findById("unit-1:unit:unit-1", Document.class, "unit_drafts"))
                .isEqualTo(unitBefore);
        assertThat(this.mongo.findById("unit-1:stage:s1-meet-alex", Document.class, "unit_drafts"))
                .isEqualTo(stageBefore);
    }

    // --- importação ---

    @Test
    void importingCreatesTheUnitTheStagesAndTheActivities() throws Exception {
        importDraft(fixture("valid"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.created").value(true));

        assertThat(count("UNIT")).isEqualTo(1);
        assertThat(count("STAGE")).isEqualTo(2);
        assertThat(count("ACTIVITY")).isEqualTo(11);
        Document stored =
                this.mongo.findById("unit-1:activity:s1-gaps-typed", Document.class, "unit_drafts");
        assertThat(stored).isNotNull();
        assertThat(stored.getString("unitKey")).isEqualTo("unit-1");
        assertThat(stored.getString("updatedBy")).isEqualTo("import");
        assertThat(((Number) stored.get("revision")).longValue()).isEqualTo(1);
        assertThat(stored.get("updatedAt")).isNotNull();
        assertThat(MAPPER.readTree(stored.getString("json"))).isEqualTo(activity(7));
        Document stage =
                this.mongo.findById("unit-1:stage:s1-meet-alex", Document.class, "unit_drafts");
        assertThat(MAPPER.readTree(stage.getString("json")).get("activities").get(0).asString())
                .isEqualTo("s1-greetings");
        // Gravar o rascunho nunca cria versão.
        assertThat(this.mongo.getCollection("unit_versions").countDocuments()).isZero();
    }

    @Test
    void reimportingChangesNothingNotEvenAnEditedActivity() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        ObjectNode edited = activity(7);
        edited.put("title", "Edited title");
        save("s1-gaps-typed", 1, edited, token).andExpect(status().isOk());

        importDraft(fixture("valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(false));

        read(DRAFT, token)
                .andExpect(
                        jsonPath("$.data.stages[0].activities[7].activity.title")
                                .value("Edited title"))
                .andExpect(jsonPath("$.data.stages[0].activities[7].revision").value(2));
        assertThat(count("ACTIVITY")).isEqualTo(11);
    }

    @Test
    void importingInvalidContentIs422AndWritesNothing() throws Exception {
        importDraft(fixture("missing-accepted-answer"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CONTENT"))
                .andExpect(jsonPath("$.errors[0].rule").exists());
        assertThat(this.mongo.getCollection("unit_drafts").countDocuments()).isZero();
    }

    @Test
    void theReassembledDraftHasTheSameHashAsThePublication() throws Exception {
        Path content =
                Path.of(System.getProperty("basedir", System.getProperty("user.dir")), "content");
        ObjectNode bundle =
                UnitBundle.fromDirectory(
                        content.resolve("units/unit-1"), content.resolve("media.json"));
        assertThat(this.drafts.importBundle("unit-1", bundle).created()).isTrue();

        String draftId = CanonicalJson.sha256Id(CanonicalJson.of(this.drafts.bundle("unit-1")));
        String versionId =
                this.publisher.publish("unit-1", bundle, false, TypeCheck.SKIP).versionId();
        assertThat(draftId).isEqualTo(versionId);
    }

    // --- leitura ---

    @Test
    void theTeamReadsTheWholeDraftInOrderWithoutProblems() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];

        read(DRAFT, token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.unit.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.revision").value(1))
                .andExpect(jsonPath("$.data.updatedBy").value("import"))
                .andExpect(jsonPath("$.data.updatedAt").exists())
                .andExpect(jsonPath("$.data.stages[0].stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.data.stages[1].stageKey").value("s2-where-from"))
                .andExpect(jsonPath("$.data.stages[0].revision").value(1))
                .andExpect(jsonPath("$.data.stages[0].updatedBy").value("import"))
                .andExpect(jsonPath("$.data.stages[0].activities.length()").value(10))
                .andExpect(
                        jsonPath("$.data.stages[0].activities[0].activityKey")
                                .value("s1-greetings"))
                .andExpect(jsonPath("$.data.stages[0].activities[0].type").value("choice"))
                .andExpect(jsonPath("$.data.stages[0].activities[0].revision").value(1))
                .andExpect(jsonPath("$.data.stages[0].activities[0].updatedAt").exists())
                // Rota da equipe: os campos x-fluveny-secret vêm junto.
                .andExpect(
                        jsonPath("$.data.stages[0].activities[7].activity.items[0].accepted[0]")
                                .value("I'm"))
                .andExpect(jsonPath("$.data.stages[1].activities[0].activityKey").value("s2-flags"))
                .andExpect(jsonPath("$.data.media").isMap())
                .andExpect(jsonPath("$.data.problems").isEmpty());

        read("/api/v1/admin/content/drafts", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].revision").value(1));
    }

    @Test
    void aUnitWithoutDraftIs404() throws Exception {
        String token = account(Role.ADMIN)[1];
        read("/api/v1/admin/content/drafts/unit-9", token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"));
    }

    // --- gravação ---

    @Test
    void savingWithTheCurrentRevisionBumpsItAndRecordsTheAuthor() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] creator = account(Role.CONTENT_CREATOR);
        ObjectNode edited = activity(7);
        edited.put("title", "Fill the Gaps");

        save("s1-gaps-typed", 1, edited, creator[1])
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activity.activityKey").value("s1-gaps-typed"))
                .andExpect(jsonPath("$.data.activity.revision").value(2))
                .andExpect(jsonPath("$.data.activity.updatedBy").value(creator[0]))
                .andExpect(jsonPath("$.data.activity.activity.title").value("Fill the Gaps"))
                .andExpect(jsonPath("$.data.problems").isEmpty());
        assertThat(this.mongo.getCollection("unit_versions").countDocuments()).isZero();
    }

    @Test
    void savingIncompleteContentIsAcceptedAndPointsTheProblem() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        ObjectNode incomplete = activity(7);
        ((ObjectNode) incomplete.get("items").get(0)).remove("accepted");

        JsonNode body =
                json(
                        save("s1-gaps-typed", 1, incomplete, token)
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.data.activity.revision").value(2)));
        List<String> pointers = new ArrayList<>();
        body.at("/data/problems")
                .forEach(problem -> {
                    if (STAGE_FILE.equals(problem.get("file").asString())) {
                        pointers.add(problem.get("pointer").asString());
                    }
                });
        assertThat(pointers).isNotEmpty().allMatch(p -> p.startsWith("/activities/7/items/0"));

        read(DRAFT, token)
                .andExpect(jsonPath("$.data.problems").isNotEmpty())
                .andExpect(
                        jsonPath("$.data.stages[0].activities[7].activity.items[0].accepted")
                                .doesNotExist());
    }

    @Test
    void anOldRevisionIs409WithTheCurrentActivity() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] creator = account(Role.CONTENT_CREATOR);
        ObjectNode first = activity(7);
        first.put("title", "First");
        save("s1-gaps-typed", 1, first, creator[1]).andExpect(status().isOk());

        ObjectNode second = activity(7);
        second.put("title", "Second");
        save("s1-gaps-typed", 1, second, account(Role.ADMIN)[1])
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"))
                .andExpect(jsonPath("$.current.activityKey").value("s1-gaps-typed"))
                .andExpect(jsonPath("$.current.revision").value(2))
                .andExpect(jsonPath("$.current.updatedBy").value(creator[0]))
                .andExpect(jsonPath("$.current.updatedAt").exists())
                .andExpect(jsonPath("$.current.activity.title").value("First"));
    }

    @RepeatedTest(5)
    void twoSavesWithTheSameRevisionLetOnlyOnePass() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String a = account(Role.CONTENT_CREATOR)[1];
        String b = account(Role.ADMIN)[1];
        ObjectNode fromA = activity(7);
        fromA.put("title", "From A");
        ObjectNode fromB = activity(7);
        fromB.put("title", "From B");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> first =
                    pool.submit(() -> {
                        start.await();
                        return save("s1-gaps-typed", 1, fromA, a)
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    });
            Future<Integer> second =
                    pool.submit(() -> {
                        start.await();
                        return save("s1-gaps-typed", 1, fromB, b)
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    });
            start.countDown();
            statuses.add(first.get());
            statuses.add(second.get());
        } finally {
            pool.shutdownNow();
        }
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        Document stored =
                this.mongo.findById("unit-1:activity:s1-gaps-typed", Document.class, "unit_drafts");
        assertThat(((Number) stored.get("revision")).longValue()).isEqualTo(2);
    }

    @Test
    void theKeyAndTheTypeNeverChange() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];

        ObjectNode otherKey = activity(7);
        otherKey.put("activityKey", "s1-other");
        save("s1-gaps-typed", 1, otherKey, token)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ACTIVITY_KEY_MISMATCH"));

        ObjectNode otherType = activity(7);
        otherType.put("type", "choice");
        save("s1-gaps-typed", 1, otherType, token)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_CHANGED"));

        read(DRAFT, token).andExpect(jsonPath("$.data.stages[0].activities[7].revision").value(1));
    }

    @Test
    void anUnknownActivityIs404() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        ObjectNode activity = activity(7);
        activity.put("activityKey", "nao-existe");
        save("nao-existe", 1, activity, token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
    }

    // --- Unidades e Estágios (história 8.2) ---

    private ResultActions send(MockHttpServletRequestBuilder request, String body, String token)
            throws Exception {
        return this.mvc.perform(
                request.cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions remove(String stageKey, long revision, String token) throws Exception {
        return this.mvc.perform(
                delete(DRAFT + "/stages/" + stageKey)
                        .param("revision", String.valueOf(revision))
                        .cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web"));
    }

    private Document stored(String id) {
        return this.mongo.findById(id, Document.class, "unit_drafts");
    }

    @Test
    void aUnitCreatedByThePanelGetsAStageThatIsStillAProblem() throws Exception {
        String[] creator = account(Role.CONTENT_CREATOR);
        String unitKey =
                json(send(
                                        post("/api/v1/admin/content/drafts"),
                                        "{\"title\":\"Second day\",\"order\":2}",
                                        creator[1])
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.data.revision").value(1))
                                .andExpect(jsonPath("$.data.updatedBy").value(creator[0])))
                        .at("/data/unitKey")
                        .asString();
        assertThat(unitKey).matches("second-day-[a-z0-9]{4}");
        expectTaken(creator[1]);

        String path = "/api/v1/admin/content/drafts/" + unitKey;
        String stageKey =
                json(send(post(path + "/stages"), "{\"title\":\"Getting there\"}", creator[1])
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.data.unitRevision").value(2)))
                        .at("/data/stage/stageKey")
                        .asString();

        // A transação gravou o Estágio e a Unidade juntos.
        Document unit = stored(unitKey + ":unit:" + unitKey);
        assertThat(((Number) unit.get("revision")).longValue()).isEqualTo(2);
        assertThat(MAPPER.readTree(unit.getString("json")).get("stages").get(0).asString())
                .isEqualTo(stageKey);
        assertThat(stored(unitKey + ":stage:" + stageKey)).isNotNull();

        JsonNode draft =
                json(
                        read(path, creator[1])
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.data.unit.stages.length()").value(1))
                                .andExpect(jsonPath("$.data.unit.stages[0]").value(stageKey))
                                .andExpect(jsonPath("$.data.stages[0].activities").isEmpty())
                                .andExpect(
                                        jsonPath("$.data.stages[0].stage.activities").isEmpty()));
        List<String> files = new ArrayList<>();
        draft.at("/data/problems").forEach(problem -> files.add(problem.get("file").asString()));
        assertThat(files).contains("units/" + unitKey + "/stages/" + stageKey + ".json");
        assertThat(this.mongo.getCollection("unit_versions").countDocuments()).isZero();
    }

    private void expectTaken(String token) throws Exception {
        send(post("/api/v1/admin/content/drafts"), "{\"title\":\"Other\",\"order\":2}", token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_ORDER_TAKEN"));
    }

    @Test
    void removingAStageTakesItAndItsActivitiesInOneTransaction() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];

        remove("s1-meet-alex", 2, token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"))
                .andExpect(jsonPath("$.current.stageKey").value("s1-meet-alex"));
        assertThat(count("STAGE")).isEqualTo(2);
        assertThat(count("ACTIVITY")).isEqualTo(11);

        remove("s1-meet-alex", 1, token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removedActivities").value(10))
                .andExpect(jsonPath("$.data.unitRevision").value(2));
        assertThat(count("STAGE")).isEqualTo(1);
        assertThat(count("ACTIVITY")).isEqualTo(1);
        assertThat(stored("unit-1:stage:s1-meet-alex")).isNull();
        assertThat(stored("unit-1:activity:s1-greetings")).isNull();
        Document unit = stored("unit-1:unit:unit-1");
        assertThat(((Number) unit.get("revision")).longValue()).isEqualTo(2);
        assertThat(MAPPER.readTree(unit.getString("json")).get("stages").toString())
                .isEqualTo("[\"s2-where-from\"]");
    }

    @Test
    void aKeyOfAPublishedVersionNeverComesBack() throws Exception {
        ObjectNode bundle = fixture("valid");
        importDraft(bundle).andExpect(status().isCreated());
        this.publisher.publish("unit-1", bundle, false, TypeCheck.SKIP);
        String token = account(Role.CONTENT_CREATOR)[1];
        remove("s1-meet-alex", 1, token).andExpect(status().isOk());

        // "S1 meet" + "alex" daria a chave removida, que existiu na versão publicada.
        this.suffixes.script.addAll(List.of("alex", "zzzz"));
        send(post(DRAFT + "/stages"), "{\"title\":\"S1 meet\"}", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stage.stageKey").value("s1-meet-zzzz"));

        // A chave criada agora também conta.
        this.suffixes.script.addAll(List.of("alex", "zzzz", "yyyy"));
        send(post(DRAFT + "/stages"), "{\"title\":\"S1 meet\"}", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stage.stageKey").value("s1-meet-yyyy"));
    }

    @RepeatedTest(5)
    void twoReordersWithTheSameRevisionLetOnlyOnePass() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String a = account(Role.CONTENT_CREATOR)[1];
        String b = account(Role.ADMIN)[1];
        String body = "{\"revision\":1,\"stages\":[\"s2-where-from\",\"s1-meet-alex\"]}";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (String token : List.of(a, b)) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return send(put(DRAFT + "/stage-order"), body, token)
                                    .andReturn()
                                    .getResponse()
                                    .getStatus();
                        }));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(((Number) stored("unit-1:unit:unit-1").get("revision")).longValue())
                .isEqualTo(2);
    }

    @Test
    void creatingAStageWhileTheUnitChangesStillAppendsIt() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Hello\",\"order\":1}", token)
                .andExpect(status().isOk());
        send(post(DRAFT + "/stages"), "{\"title\":\"Stage 3\"}", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.unitRevision").value(3));
        read(DRAFT, token)
                .andExpect(jsonPath("$.data.unit.title").value("Hello"))
                .andExpect(jsonPath("$.data.unit.stages.length()").value(3));
    }

    @Test
    void aStaleRevisionRollsTheWholeRemovalBack() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        Document unitBefore = stored("unit-1:unit:unit-1");
        Document stageBefore = stored("unit-1:stage:s1-meet-alex");
        Document activityBefore = stored("unit-1:activity:s1-greetings");
        List<String> activities = new ArrayList<>();
        MAPPER.readTree(stageBefore.getString("json"))
                .get("activities")
                .forEach(key -> activities.add(key.asString()));
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        StageRemoval staleUnit =
                this.store.removeStage(
                        "unit-1",
                        "s1-meet-alex",
                        1,
                        activities,
                        9,
                        "{\"changed\":true}",
                        "someone",
                        at);
        assertThat(staleUnit.outcome()).isEqualTo(StageRemoval.Outcome.UNIT_CHANGED);
        assertThat(staleUnit.removedActivities()).isZero();

        StageRemoval staleStage =
                this.store.removeStage(
                        "unit-1",
                        "s1-meet-alex",
                        9,
                        activities,
                        1,
                        "{\"changed\":true}",
                        "someone",
                        at);
        assertThat(staleStage.outcome()).isEqualTo(StageRemoval.Outcome.STAGE_CHANGED);

        // A exceção desfez a transação: o Estágio e as Atividades já apagados voltaram.
        assertThat(stored("unit-1:unit:unit-1")).isEqualTo(unitBefore);
        assertThat(stored("unit-1:stage:s1-meet-alex")).isEqualTo(stageBefore);
        assertThat(stored("unit-1:activity:s1-greetings")).isEqualTo(activityBefore);
        assertThat(count("STAGE")).isEqualTo(2);
        assertThat(count("ACTIVITY")).isEqualTo(11);
    }

    @RepeatedTest(5)
    void twoStagesCreatedAtOnceBothLand() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String a = account(Role.CONTENT_CREATOR)[1];
        String b = account(Role.ADMIN)[1];

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> keys = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            for (String[] call :
                    List.of(new String[] {a, "Stage A"}, new String[] {b, "Stage B"})) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return json(send(
                                                    post(DRAFT + "/stages"),
                                                    "{\"title\":\"" + call[1] + "\"}",
                                                    call[0])
                                            .andExpect(status().isCreated()))
                                    .at("/data/stage/stageKey")
                                    .asString();
                        }));
            }
            start.countDown();
            for (Future<String> future : futures) {
                keys.add(future.get());
            }
        } finally {
            pool.shutdownNow();
        }
        Document unit = stored("unit-1:unit:unit-1");
        List<String> stages = new ArrayList<>();
        MAPPER.readTree(unit.getString("json"))
                .get("stages")
                .forEach(key -> stages.add(key.asString()));
        assertThat(stages).hasSize(4).containsAll(keys);
        assertThat(((Number) unit.get("revision")).longValue()).isEqualTo(3);
        assertThat(count("STAGE")).isEqualTo(4);
        keys.forEach(key -> assertThat(stored("unit-1:stage:" + key)).isNotNull());
    }

    // --- Atividades (história 8.3) ---

    private static final String STAGE = DRAFT + "/stages/s1-meet-alex";

    private List<String> activitiesOf(String stageKey) throws Exception {
        List<String> keys = new ArrayList<>();
        MAPPER.readTree(stored("unit-1:stage:" + stageKey).getString("json"))
                .get("activities")
                .forEach(key -> keys.add(key.asString()));
        return keys;
    }

    @Test
    void creatingAnActivityAppendsItInOneTransaction() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String[] creator = account(Role.CONTENT_CREATOR);
        String activityKey =
                json(send(post(STAGE + "/activities"), "{\"type\":\"choice\"}", creator[1])
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.data.activity.revision").value(1))
                                .andExpect(jsonPath("$.data.activity.updatedBy").value(creator[0]))
                                .andExpect(jsonPath("$.data.stageRevision").value(2))
                                .andExpect(jsonPath("$.data.problems").isNotEmpty()))
                        .at("/data/activity/activityKey")
                        .asString();
        assertThat(activityKey).matches("choice-[a-z0-9]{4}");
        Document activity = stored("unit-1:activity:" + activityKey);
        assertThat(MAPPER.readTree(activity.getString("json")).toString())
                .isEqualTo("{\"type\":\"choice\",\"activityKey\":\"" + activityKey + "\"}");
        Document stage = stored("unit-1:stage:s1-meet-alex");
        assertThat(((Number) stage.get("revision")).longValue()).isEqualTo(2);
        assertThat(activitiesOf("s1-meet-alex")).hasSize(11).last().isEqualTo(activityKey);
        assertThat(this.mongo.getCollection("unit_versions").countDocuments()).isZero();
    }

    @Test
    void anActivityKeyOfAPublishedVersionNeverComesBack() throws Exception {
        ObjectNode bundle = fixture("valid");
        ((ObjectNode) bundle.get("stages").get(1).get("activities").get(0))
                .put("activityKey", "choice-old1");
        importDraft(bundle).andExpect(status().isCreated());
        this.publisher.publish("unit-1", bundle, false, TypeCheck.SKIP);
        String token = account(Role.CONTENT_CREATOR)[1];
        long revision =
                ((Number) stored("unit-1:activity:choice-old1").get("revision")).longValue();
        this.mvc
                .perform(
                        delete(DRAFT + "/stages/s2-where-from/activities/choice-old1")
                                .param("revision", String.valueOf(revision))
                                .cookie(new Cookie("fluveny_session", token))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isOk());

        this.suffixes.script.addAll(List.of("old1", "new1"));
        send(post(STAGE + "/activities"), "{\"type\":\"choice\"}", token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.activity.activityKey").value("choice-new1"));
    }

    @Test
    void removingAnActivityTakesTheDocumentAndTheKeyTogether() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        this.mvc
                .perform(
                        delete(STAGE + "/activities/s1-greetings")
                                .param("revision", "1")
                                .cookie(new Cookie("fluveny_session", token))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stageRevision").value(2));
        assertThat(stored("unit-1:activity:s1-greetings")).isNull();
        assertThat(count("ACTIVITY")).isEqualTo(10);
        assertThat(activitiesOf("s1-meet-alex")).hasSize(9).doesNotContain("s1-greetings");
        assertThat(((Number) stored("unit-1:stage:s1-meet-alex").get("revision")).longValue())
                .isEqualTo(2);
    }

    @Test
    void aStaleRevisionRollsTheWholeActivityRemovalBack() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        Document stageBefore = stored("unit-1:stage:s1-meet-alex");
        Document activityBefore = stored("unit-1:activity:s1-greetings");
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        ActivityRemoval staleStage =
                this.store.removeActivity(
                        "unit-1",
                        "s1-meet-alex",
                        "s1-greetings",
                        1,
                        9,
                        "{\"changed\":true}",
                        "someone",
                        at);
        assertThat(staleStage.outcome()).isEqualTo(ActivityRemoval.Outcome.STAGE_CHANGED);

        ActivityRemoval staleActivity =
                this.store.removeActivity(
                        "unit-1",
                        "s1-meet-alex",
                        "s1-greetings",
                        9,
                        1,
                        "{\"changed\":true}",
                        "someone",
                        at);
        assertThat(staleActivity.outcome()).isEqualTo(ActivityRemoval.Outcome.ACTIVITY_CHANGED);

        // A exceção desfez a transação: a Atividade já apagada voltou.
        assertThat(stored("unit-1:stage:s1-meet-alex")).isEqualTo(stageBefore);
        assertThat(stored("unit-1:activity:s1-greetings")).isEqualTo(activityBefore);
        assertThat(count("ACTIVITY")).isEqualTo(11);

        String token = account(Role.CONTENT_CREATOR)[1];
        this.mvc
                .perform(
                        delete(STAGE + "/activities/s1-greetings")
                                .param("revision", "2")
                                .cookie(new Cookie("fluveny_session", token))
                                .header("X-Fluveny-Client", "web"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"))
                .andExpect(jsonPath("$.current.activityKey").value("s1-greetings"));
        assertThat(stored("unit-1:activity:s1-greetings")).isEqualTo(activityBefore);
    }

    @Test
    void reorderingActivitiesBumpsTheStage() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String token = account(Role.CONTENT_CREATOR)[1];
        List<String> reversed = new ArrayList<>(activitiesOf("s1-meet-alex")).reversed();
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", 1);
        reversed.forEach(body.putArray("activities")::add);
        send(put(STAGE + "/activity-order"), body.toString(), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage.revision").value(2));
        assertThat(activitiesOf("s1-meet-alex")).isEqualTo(reversed);
        send(put(STAGE + "/activity-order"), body.toString(), token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"));
    }

    @RepeatedTest(5)
    void twoActivitiesCreatedAtOnceBothLand() throws Exception {
        importDraft(fixture("valid")).andExpect(status().isCreated());
        String a = account(Role.CONTENT_CREATOR)[1];
        String b = account(Role.ADMIN)[1];

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> keys = new ArrayList<>();
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            for (String[] call : List.of(new String[] {a, "choice"}, new String[] {b, "gaps"})) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return json(send(
                                                    post(STAGE + "/activities"),
                                                    "{\"type\":\"" + call[1] + "\"}",
                                                    call[0])
                                            .andExpect(status().isCreated()))
                                    .at("/data/activity/activityKey")
                                    .asString();
                        }));
            }
            start.countDown();
            for (Future<String> future : futures) {
                keys.add(future.get());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(activitiesOf("s1-meet-alex")).hasSize(12).containsAll(keys);
        assertThat(((Number) stored("unit-1:stage:s1-meet-alex").get("revision")).longValue())
                .isEqualTo(3);
        assertThat(count("ACTIVITY")).isEqualTo(13);
        keys.forEach(key -> assertThat(stored("unit-1:activity:" + key)).isNotNull());
    }
}
