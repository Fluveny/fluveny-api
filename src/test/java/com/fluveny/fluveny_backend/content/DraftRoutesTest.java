package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.content.draft.DraftKind;
import com.fluveny.fluveny_backend.content.draft.UnitDraftEntry;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * As rotas do rascunho (história 8.1), sem Mongo: a matriz de autorização (anônimo 401, {@code
 * STUDENT} 403, {@code CONTENT_CREATOR} e {@code ADMIN} ok nas rotas da equipe; só o token de
 * deploy na importação) e, com o editor desligado, {@code 404 DRAFTS_DISABLED} em todas sem tocar
 * no banco. A matriz contra o Mongo fica no {@link ContentDraftIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, DraftRoutesTest.Store.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.content.drafts-enabled=true"
        })
class DraftRoutesTest {

    static final String TOKEN = UUID.randomUUID().toString();

    private static final String LIST = "/api/v1/admin/content/drafts";

    private static final String DRAFT = LIST + "/unit-1";

    private static final String SAVE = DRAFT + "/activities/s1-greetings";

    private static final String IMPORT = "/api/v1/admin/content/units/unit-1/draft";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @DynamicPropertySource
    static void tokenHash(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
    }

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    @Autowired private InMemoryDraftStore store;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.store.entries.clear();
        this.store.calls.set(0);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Store {

        @Bean
        @Primary
        InMemoryDraftStore inMemoryDrafts() {
            return new InMemoryDraftStore();
        }
    }

    /** {@code unit_drafts} em memória, contando cada chamada. */
    static class InMemoryDraftStore implements UnitDraftStore {

        final Map<String, UnitDraftEntry> entries = new ConcurrentHashMap<>();

        final AtomicInteger calls = new AtomicInteger();

        @Override
        public synchronized boolean insertAll(List<UnitDraftEntry> list) {
            this.calls.incrementAndGet();
            if (list.stream().anyMatch(entry -> this.entries.containsKey(entry.id()))) {
                return false;
            }
            list.forEach(entry -> this.entries.put(entry.id(), entry));
            return true;
        }

        @Override
        public List<UnitDraftEntry> findByUnit(String unitKey) {
            this.calls.incrementAndGet();
            return this.entries.values().stream()
                    .filter(entry -> entry.unitKey().equals(unitKey))
                    .toList();
        }

        @Override
        public List<UnitDraftEntry> findUnits() {
            this.calls.incrementAndGet();
            return this.entries.values().stream()
                    .filter(entry -> entry.kind().name().equals("UNIT"))
                    .toList();
        }

        @Override
        public Optional<UnitDraftEntry> findById(String id) {
            this.calls.incrementAndGet();
            return Optional.ofNullable(this.entries.get(id));
        }

        @Override
        public boolean exists(String unitKey) {
            this.calls.incrementAndGet();
            return this.entries.values().stream()
                    .anyMatch(entry -> entry.unitKey().equals(unitKey));
        }

        @Override
        public synchronized Optional<UnitDraftEntry> updateIfRevision(
                String id, long expectedRevision, String json, String updatedBy, Instant at) {
            this.calls.incrementAndGet();
            UnitDraftEntry current = this.entries.get(id);
            if (current == null || current.revision() != expectedRevision) {
                return Optional.empty();
            }
            UnitDraftEntry saved =
                    new UnitDraftEntry(
                            current.unitKey(),
                            current.kind(),
                            current.key(),
                            json,
                            current.media(),
                            expectedRevision + 1,
                            updatedBy,
                            at);
            this.entries.put(id, saved);
            return Optional.of(saved);
        }
    }

    static ObjectNode validBundle() throws Exception {
        Path root = Path.of(DraftRoutesTest.class.getResource("/content-fixtures/valid").toURI());
        return UnitBundle.fromDirectory(root.resolve("units/unit-1"), root.resolve("media.json"));
    }

    String token(Role role) {
        boolean student = role == Role.STUDENT;
        Instant now = Instant.now();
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
                                        student ? UUID.randomUUID() : null,
                                        "Nome",
                                        null,
                                        student ? "0.1" : null,
                                        student ? "0.2" : null,
                                        student ? now : null,
                                        now,
                                        now,
                                        null,
                                        null))
                        .orElseThrow();
        return this.sessions.create(id, role).token();
    }

    ResultActions importDraft() throws Exception {
        return this.mvc.perform(
                post(IMPORT)
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBundle().toString()));
    }

    static MockHttpServletRequestBuilder saveRequest() throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", 1);
        body.set("activity", validBundle().get("stages").get(0).get("activities").get(0));
        return put(SAVE).contentType(MediaType.APPLICATION_JSON).content(body.toString());
    }

    ResultActions asSession(MockHttpServletRequestBuilder request, String token) throws Exception {
        return this.mvc.perform(
                request.cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web"));
    }

    static void expectProblem(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void anonymousIs401OnTheTeamRoutesAndTheImport() throws Exception {
        for (MockHttpServletRequestBuilder request :
                List.of(get(LIST), get(DRAFT), saveRequest(), post(IMPORT))) {
            expectProblem(
                    this.mvc.perform(request.header("X-Fluveny-Client", "web")),
                    401,
                    "UNAUTHENTICATED");
        }
        assertThat(this.store.calls).hasValue(0);
    }

    @Test
    void aStudentIs403() throws Exception {
        String token = token(Role.STUDENT);
        for (MockHttpServletRequestBuilder request :
                List.of(get(LIST), get(DRAFT), saveRequest())) {
            expectProblem(asSession(request, token), 403, "ACCESS_DENIED");
        }
        assertThat(this.store.calls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void theTeamCannotImport(String role) throws Exception {
        String token = token(Role.valueOf(role));
        expectProblem(
                asSession(
                        post(IMPORT)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validBundle().toString()),
                        token),
                403,
                "ACCESS_DENIED");
        assertThat(this.store.calls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void contentCreatorAndAdminReadAndSave(String role) throws Exception {
        importDraft()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.created").value(true));
        String token = token(Role.valueOf(role));

        asSession(get(LIST), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"));
        asSession(get(DRAFT), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages.length()").value(2))
                .andExpect(jsonPath("$.data.problems").isEmpty());
        asSession(saveRequest(), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activity.revision").value(2));
        importDraft().andExpect(status().isOk()).andExpect(jsonPath("$.data.created").value(false));
    }

    @Test
    void savingWithoutTheClientHeaderIsRefused() throws Exception {
        importDraft().andExpect(status().isCreated());
        String token = token(Role.CONTENT_CREATOR);
        expectProblem(
                this.mvc.perform(saveRequest().cookie(new Cookie("fluveny_session", token))),
                403,
                "CLIENT_HEADER_REQUIRED");
    }

    ResultActions importBundle(String unitKey, ObjectNode bundle) throws Exception {
        return this.mvc.perform(
                post("/api/v1/admin/content/units/" + unitKey + "/draft")
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bundle.toString()));
    }

    private void unitEntry(String unitKey, int order) {
        UnitDraftEntry entry =
                new UnitDraftEntry(
                        unitKey,
                        DraftKind.UNIT,
                        unitKey,
                        "{\"unitKey\":\"" + unitKey + "\",\"order\":" + order + "}",
                        "{}",
                        1,
                        UnitDraftEntry.IMPORT,
                        Instant.now());
        this.store.entries.put(entry.id(), entry);
    }

    @Test
    void theListComesByOrder() throws Exception {
        unitEntry("unit-a", 2);
        unitEntry("unit-b", 1);
        asSession(get(LIST), token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-b"))
                .andExpect(jsonPath("$.data[1].unitKey").value("unit-a"));
    }

    @Test
    void savingOnAUnitWithoutDraftIs404() throws Exception {
        expectProblem(
                asSession(saveRequest(), token(Role.CONTENT_CREATOR)), 404, "DRAFT_NOT_FOUND");
    }

    @Test
    void anActivityThatIsNotAnObjectIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", 1);
        body.put("activity", "not an object");
        expectProblem(
                asSession(
                        put(SAVE).contentType(MediaType.APPLICATION_JSON).content(body.toString()),
                        token(Role.CONTENT_CREATOR)),
                400,
                "VALIDATION_FAILED");
    }

    @Test
    void aBundleOfAnotherUnitIs422AndWritesNothing() throws Exception {
        expectProblem(importBundle("unit-2", validBundle()), 422, "UNIT_KEY_MISMATCH");
        assertThat(this.store.entries).isEmpty();
    }

    @Test
    void aMalformedKeyIs400() throws Exception {
        String token = token(Role.CONTENT_CREATOR);
        expectProblem(asSession(get(LIST + "/Unit_1"), token), 400, "INVALID_ID");
        expectProblem(importBundle("Unit_1", validBundle()), 400, "INVALID_ID");
        assertThat(this.store.entries).isEmpty();
    }

    @Test
    void reimportingOverAnExistingDraftIgnoresAnInvalidBundle() throws Exception {
        importDraft().andExpect(status().isCreated());
        int before = this.store.entries.size();
        ObjectNode invalid = validBundle();
        invalid.remove("media");
        importBundle("unit-1", invalid)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(false));
        assertThat(this.store.entries).hasSize(before);
    }

    @Nested
    @TestPropertySource(properties = "fluveny.content.drafts-enabled=false")
    class Disabled {

        @ParameterizedTest
        @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
        void everyTeamRouteIs404(String role) throws Exception {
            String token = token(Role.valueOf(role));
            for (MockHttpServletRequestBuilder request :
                    List.of(get(LIST), get(DRAFT), saveRequest())) {
                expectProblem(asSession(request, token), 404, "DRAFTS_DISABLED");
            }
            assertThat(store.calls).hasValue(0);
        }

        @Test
        void theImportIs404() throws Exception {
            expectProblem(importDraft(), 404, "DRAFTS_DISABLED");
            assertThat(store.calls).hasValue(0);
        }

        @Test
        void aStudentStillGets403() throws Exception {
            expectProblem(asSession(get(DRAFT), token(Role.STUDENT)), 403, "ACCESS_DENIED");
        }
    }
}
