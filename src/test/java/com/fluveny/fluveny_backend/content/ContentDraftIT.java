package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.content.infrastructure.ContentIndexes;
import com.fluveny.fluveny_backend.content.publication.CanonicalJson;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O rascunho de Unidade contra o Mongo 8 em replica set (história 8.1): a matriz de I/O da spec
 * inteira, o hash do rascunho remontado igual ao da publicação e a gravação concorrente com a mesma
 * revisão (uma passa, a outra recebe {@code 409 DRAFT_CONFLICT}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
@TestPropertySource(
        properties = {"fluveny.content.drafts-enabled=true", "fluveny.mail.dispatch.enabled=false"})
class ContentDraftIT {

    static final String TOKEN = UUID.randomUUID().toString();

    private static final String IMPORT = "/api/v1/admin/content/units/unit-1/draft";

    private static final String DRAFT = "/api/v1/admin/content/drafts/unit-1";

    private static final String STAGE_FILE = "units/unit-1/stages/s1-meet-alex.json";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @DynamicPropertySource
    static void tokenHash(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
    }

    @Autowired private MockMvc mvc;

    @Autowired private MongoTemplate mongo;

    @Autowired private ContentIndexes indexes;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    @Autowired private UnitDrafts drafts;

    @Autowired private PublishUnitVersion publisher;

    @BeforeEach
    void clean() {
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
}
