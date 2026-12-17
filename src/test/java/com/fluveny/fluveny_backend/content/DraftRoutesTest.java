package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import com.fluveny.fluveny_backend.content.draft.KeySuffixes;
import com.fluveny.fluveny_backend.content.draft.UnitDraftEntry;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.StageRemoval;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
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

    @Autowired private InMemoryVersions versions;

    @Autowired private ScriptedSuffixes suffixes;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.store.entries.clear();
        this.store.calls.set(0);
        this.versions.versions.clear();
        this.suffixes.reset();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Store {

        @Bean
        @Primary
        InMemoryDraftStore inMemoryDrafts() {
            return new InMemoryDraftStore();
        }

        @Bean
        @Primary
        InMemoryVersions inMemoryVersions() {
            return new InMemoryVersions();
        }

        @Bean
        @Primary
        ScriptedSuffixes scriptedSuffixes() {
            return new ScriptedSuffixes();
        }
    }

    /** Os sufixos do roteiro, em ordem; sem roteiro, {@code a000}, {@code a001}... */
    static class ScriptedSuffixes implements KeySuffixes {

        final Deque<String> script = new ArrayDeque<>();

        private final AtomicInteger next = new AtomicInteger();

        synchronized void reset() {
            this.script.clear();
            this.next.set(0);
        }

        @Override
        public synchronized String next() {
            String scripted = this.script.poll();
            return (scripted != null)
                    ? scripted
                    : String.format("a%03d", this.next.getAndIncrement() % 1000);
        }
    }

    /** {@code unit_versions} em memória. */
    static class InMemoryVersions implements UnitVersionStore {

        final Map<String, UnitVersion> versions = new ConcurrentHashMap<>();

        @Override
        public boolean insertIfAbsent(UnitVersion version) {
            return this.versions.putIfAbsent(version.id(), version) == null;
        }

        @Override
        public Optional<UnitVersion> findById(String id) {
            return Optional.ofNullable(this.versions.get(id));
        }

        @Override
        public List<UnitVersion> findAllById(Collection<String> ids) {
            return ids.stream().map(this.versions::get).filter(v -> v != null).toList();
        }

        @Override
        public List<UnitVersion> findByUnit(String unitKey) {
            return this.versions.values().stream()
                    .filter(version -> version.unitKey().equals(unitKey))
                    .toList();
        }

        @Override
        public List<UnitVersionMeta> findAllMeta() {
            return this.versions.values().stream()
                    .map(version ->
                            new UnitVersionMeta(
                                    version.id(),
                                    version.unitKey(),
                                    version.order(),
                                    version.createdAt()))
                    .toList();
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

        @Override
        public synchronized Optional<UnitDraftEntry> insertStage(
                UnitDraftEntry stage,
                long unitRevision,
                String unitJson,
                String updatedBy,
                Instant at) {
            this.calls.incrementAndGet();
            String unitId = UnitDraftEntry.id(stage.unitKey(), DraftKind.UNIT, stage.unitKey());
            if (this.entries.containsKey(stage.id())) {
                return Optional.empty();
            }
            Optional<UnitDraftEntry> unit =
                    updateIfRevision(unitId, unitRevision, unitJson, updatedBy, at);
            unit.ifPresent(ignored -> this.entries.put(stage.id(), stage));
            return unit;
        }

        @Override
        public synchronized StageRemoval removeStage(
                String unitKey,
                String stageKey,
                long stageRevision,
                List<String> activityKeys,
                long unitRevision,
                String unitJson,
                String updatedBy,
                Instant at) {
            this.calls.incrementAndGet();
            String stageId = UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey);
            String unitId = UnitDraftEntry.id(unitKey, DraftKind.UNIT, unitKey);
            UnitDraftEntry stage = this.entries.get(stageId);
            if (stage == null || stage.revision() != stageRevision) {
                return new StageRemoval(StageRemoval.Outcome.STAGE_CHANGED, 0, null);
            }
            UnitDraftEntry unit = this.entries.get(unitId);
            if (unit == null || unit.revision() != unitRevision) {
                return new StageRemoval(StageRemoval.Outcome.UNIT_CHANGED, 0, null);
            }
            this.entries.remove(stageId);
            long removed =
                    activityKeys.stream()
                            .filter(key ->
                                    this.entries.remove(
                                                    UnitDraftEntry.id(
                                                            unitKey, DraftKind.ACTIVITY, key))
                                            != null)
                            .count();
            UnitDraftEntry saved =
                    updateIfRevision(unitId, unitRevision, unitJson, updatedBy, at).orElseThrow();
            return new StageRemoval(StageRemoval.Outcome.REMOVED, removed, saved);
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

    static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    /** As rotas da 8.2, com corpos válidos. */
    static List<MockHttpServletRequestBuilder> unitAndStageRoutes() {
        return List.of(
                post(LIST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Second day\",\"order\":2}"),
                put(DRAFT + "/unit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"title\":\"Unit 1\",\"order\":1}"),
                post(DRAFT + "/stages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Stage 3\"}"),
                put(DRAFT + "/stages/s1-meet-alex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"title\":\"Meet Alex\"}"),
                put(DRAFT + "/stage-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"revision\":1,\"stages\":[\"s2-where-from\",\"s1-meet-alex\"]}"),
                delete(DRAFT + "/stages/s1-meet-alex").param("revision", "1"));
    }

    @Test
    void anonymousIs401OnTheUnitAndStageRoutes() throws Exception {
        for (MockHttpServletRequestBuilder request : unitAndStageRoutes()) {
            expectProblem(
                    this.mvc.perform(request.header("X-Fluveny-Client", "web")),
                    401,
                    "UNAUTHENTICATED");
        }
        assertThat(this.store.calls).hasValue(0);
    }

    @Test
    void aStudentIs403OnTheUnitAndStageRoutes() throws Exception {
        String token = token(Role.STUDENT);
        for (MockHttpServletRequestBuilder request : unitAndStageRoutes()) {
            expectProblem(asSession(request, token), 403, "ACCESS_DENIED");
        }
        assertThat(this.store.calls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void contentCreatorAndAdminUseTheUnitAndStageRoutes(String role) throws Exception {
        importDraft().andExpect(status().isCreated());
        String token = token(Role.valueOf(role));
        List<Integer> expected = List.of(201, 200, 201, 200, 200, 200);
        List<MockHttpServletRequestBuilder> routes = unitAndStageRoutes();
        for (int i = 0; i < routes.size(); i++) {
            int code = expected.get(i);
            // A criação de Estágio sobe a revisão da Unidade: a ordem é relida.
            MockHttpServletRequestBuilder request = routes.get(i);
            if (i == 4) {
                long revision = this.store.entries.get("unit-1:unit:unit-1").revision();
                String third =
                        this.store.entries.values().stream()
                                .filter(entry ->
                                        entry.kind() == DraftKind.STAGE
                                                && entry.key().startsWith("stage-3-"))
                                .findFirst()
                                .orElseThrow()
                                .key();
                request =
                        put(DRAFT + "/stage-order")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"revision\":"
                                                + revision
                                                + ",\"stages\":[\""
                                                + third
                                                + "\",\"s2-where-from\",\"s1-meet-alex\"]}");
            }
            if (i == 5) {
                request =
                        delete(DRAFT + "/stages/s1-meet-alex")
                                .param(
                                        "revision",
                                        String.valueOf(
                                                this.store
                                                        .entries
                                                        .get("unit-1:stage:s1-meet-alex")
                                                        .revision()));
            }
            asSession(request, token).andExpect(status().is(code));
        }
    }

    // --- Unidades e Estágios (história 8.2) ---

    ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return asSession(
                request.contentType(MediaType.APPLICATION_JSON).content(body),
                token(Role.CONTENT_CREATOR));
    }

    @Test
    void creatingAUnitGeneratesTheKeyAndStartsEmpty() throws Exception {
        send(post(LIST), "{\"title\":\"Second day\",\"order\":2}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.unitKey").value("second-day-a000"))
                .andExpect(jsonPath("$.data.unit.unitKey").value("second-day-a000"))
                .andExpect(jsonPath("$.data.unit.order").value(2))
                .andExpect(jsonPath("$.data.unit.schemaVersion").value(1))
                .andExpect(jsonPath("$.data.unit.title").value("Second day"))
                .andExpect(jsonPath("$.data.unit.stages").isEmpty())
                .andExpect(jsonPath("$.data.unit.usefulExpressions").isEmpty())
                .andExpect(jsonPath("$.data.revision").value(1))
                .andExpect(jsonPath("$.data.stages").isEmpty())
                .andExpect(jsonPath("$.data.media").isEmpty());
    }

    @Test
    void theSlugDropsAccentsAndIsCut() throws Exception {
        send(post(LIST), "{\"title\":\"  Ação & Reação: um título bem comprido!\",\"order\":3}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.unitKey").value("acao-reacao-um-titulo-be-a000"));
        send(post(LIST), "{\"title\":\"!!!\",\"order\":4}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.unitKey").value("unit-a001"));
    }

    @Test
    void aTakenOrderIs409() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(
                send(post(LIST), "{\"title\":\"Other\",\"order\":1}"), 409, "UNIT_ORDER_TAKEN");
    }

    @Test
    void theOrderOfAPublishedUnitWithoutDraftIsTaken() throws Exception {
        this.versions.insertIfAbsent(
                new UnitVersion("sha256:" + "2".repeat(64), "unit-7", 1, 7, "{}", Instant.now()));
        this.versions.insertIfAbsent(
                new UnitVersion("sha256:" + "3".repeat(64), "unit-1", 1, 3, "{}", Instant.now()));
        expectProblem(
                send(post(LIST), "{\"title\":\"Other\",\"order\":7}"), 409, "UNIT_ORDER_TAKEN");
        // Com rascunho, vale a ordem do rascunho (unit-1 tem 1), não a da versão.
        importDraft().andExpect(status().isCreated());
        send(post(LIST), "{\"title\":\"Other\",\"order\":3}").andExpect(status().isCreated());
        // A própria Unidade não conflita com a ordem das versões dela.
        send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Unit 1\",\"order\":1}")
                .andExpect(status().isOk());
    }

    @Test
    void aTooLongTitleIs400() throws Exception {
        expectProblem(
                send(post(LIST), "{\"title\":\"" + "a".repeat(201) + "\",\"order\":2}"),
                400,
                "VALIDATION_FAILED");
        importDraft().andExpect(status().isCreated());
        expectProblem(
                send(
                        post(DRAFT + "/stages"),
                        "{\"title\":\"Stage\",\"completion\":\"" + "a".repeat(201) + "\"}"),
                400,
                "VALIDATION_FAILED");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"title\":\"  \",\"order\":2}",
                "{\"order\":2}",
                "{\"title\":\"Unit\"}",
                "{\"title\":\"Unit\",\"order\":0}"
            })
    void anInvalidUnitIs400(String body) throws Exception {
        expectProblem(send(post(LIST), body), 400, "VALIDATION_FAILED");
        assertThat(this.store.entries).isEmpty();
    }

    @Test
    void aBlankStageTitleIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(send(post(DRAFT + "/stages"), "{\"title\":\" \"}"), 400, "VALIDATION_FAILED");
        expectProblem(
                send(put(DRAFT + "/stages/s1-meet-alex"), "{\"revision\":1,\"title\":\"\"}"),
                400,
                "VALIDATION_FAILED");
    }

    @Test
    void editingTheUnitKeepsTheKey() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Hello again\",\"order\":5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.unit.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.unit.title").value("Hello again"))
                .andExpect(jsonPath("$.data.unit.order").value(5))
                .andExpect(jsonPath("$.data.unit.stages.length()").value(2))
                .andExpect(jsonPath("$.data.revision").value(2));
        expectProblem(
                        send(
                                put(DRAFT + "/unit"),
                                "{\"revision\":1,\"title\":\"Stale\",\"order\":5}"),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.current.revision").value(2))
                .andExpect(jsonPath("$.current.unit.title").value("Hello again"));
    }

    @Test
    void editingTheUnitToAnotherUnitsOrderIs409() throws Exception {
        importDraft().andExpect(status().isCreated());
        unitEntry("unit-a", 2);
        expectProblem(
                send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Unit\",\"order\":2}"),
                409,
                "UNIT_ORDER_TAKEN");
    }

    @Test
    void editingAUnitWithoutDraftIs404() throws Exception {
        expectProblem(
                send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Unit\",\"order\":1}"),
                404,
                "DRAFT_NOT_FOUND");
    }

    @Test
    void aNewStageGoesToTheEndAndBumpsTheUnit() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(post(DRAFT + "/stages"), "{\"title\":\"Stage 3\",\"completion\":\"You did it.\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stage.stageKey").value("stage-3-a000"))
                .andExpect(jsonPath("$.data.stage.stage.title").value("Stage 3"))
                .andExpect(jsonPath("$.data.stage.stage.completion").value("You did it."))
                .andExpect(jsonPath("$.data.stage.stage.activities").isEmpty())
                .andExpect(jsonPath("$.data.stage.revision").value(1))
                .andExpect(jsonPath("$.data.stage.activities").isEmpty())
                .andExpect(jsonPath("$.data.unitRevision").value(2))
                .andExpect(jsonPath("$.data.problems").isNotEmpty());
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(jsonPath("$.data.unit.stages[2]").value("stage-3-a000"))
                .andExpect(jsonPath("$.data.stages[2].stageKey").value("stage-3-a000"));
    }

    @Test
    void aStageOnAUnitWithoutDraftIs404() throws Exception {
        expectProblem(
                send(post(DRAFT + "/stages"), "{\"title\":\"Stage\"}"), 404, "DRAFT_NOT_FOUND");
    }

    @Test
    void aCreatedUnitWithAStageShowsTheEmptyStageAsAProblem() throws Exception {
        String unitKey =
                MAPPER.readTree(
                                send(post(LIST), "{\"title\":\"Second day\",\"order\":2}")
                                        .andExpect(status().isCreated())
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .at("/data/unitKey")
                        .asString();
        send(post(LIST + "/" + unitKey + "/stages"), "{\"title\":\"Getting there\"}")
                .andExpect(status().isCreated());
        asSession(get(LIST + "/" + unitKey), token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.stages.length()").value(1))
                .andExpect(jsonPath("$.data.unit.stages[0]").value("getting-there-a001"))
                .andExpect(jsonPath("$.data.stages[0].stage.activities").isEmpty())
                .andExpect(jsonPath("$.data.stages[0].activities").isEmpty())
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.file == 'units/"
                                                + unitKey
                                                + "/stages/getting-there-a001.json')]")
                                .isNotEmpty());
    }

    @Test
    void aKeyUsedByTheDraftOrByAVersionNeverComesBack() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode published = validBundle();
        ((ObjectNode) published.get("stages").get(1)).put("stageKey", "stage-1-bbbb");
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "0".repeat(64),
                        "unit-1",
                        1,
                        1,
                        published.toString(),
                        Instant.now()));
        // aaaa: chave de uma Atividade do rascunho; bbbb: chave de Estágio de uma versão.
        this.store.entries.put(
                "unit-1:activity:stage-1-aaaa",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.ACTIVITY,
                        "stage-1-aaaa",
                        "{}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "cccc"));
        send(post(DRAFT + "/stages"), "{\"title\":\"Stage 1\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stage.stageKey").value("stage-1-cccc"));
    }

    @Test
    void fiveCollisionsAre500() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.entries.put(
                "unit-1:stage:stage-1-aaaa",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.STAGE,
                        "stage-1-aaaa",
                        "{}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        for (int i = 0; i < 20; i++) {
            this.suffixes.script.add("aaaa");
        }
        int before = this.store.entries.size();
        expectProblem(
                send(post(DRAFT + "/stages"), "{\"title\":\"Stage 1\"}"), 500, "INTERNAL_ERROR");
        assertThat(this.store.entries).hasSize(before);
    }

    @Test
    void aUnitKeyOfAVersionNeverComesBack() throws Exception {
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "1".repeat(64), "second-day-aaaa", 1, 9, "{}", Instant.now()));
        unitEntry("second-day-bbbb", 8);
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "cccc"));
        send(post(LIST), "{\"title\":\"Second day\",\"order\":2}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.unitKey").value("second-day-cccc"));
    }

    @Test
    void editingAStageKeepsTheKeyAndTheActivities() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(
                        put(DRAFT + "/stages/s1-meet-alex"),
                        "{\"revision\":1,\"title\":\"Meet Alex again\",\"completion\":\"Done.\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage.stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.data.stage.stage.title").value("Meet Alex again"))
                .andExpect(jsonPath("$.data.stage.stage.completion").value("Done."))
                .andExpect(jsonPath("$.data.stage.stage.activities.length()").value(10))
                .andExpect(jsonPath("$.data.stage.revision").value(2))
                .andExpect(jsonPath("$.data.unitRevision").value(1));
        send(put(DRAFT + "/stages/s1-meet-alex"), "{\"revision\":2,\"title\":\"Meet Alex\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage.stage.completion").value("Done."));
        send(
                        put(DRAFT + "/stages/s1-meet-alex"),
                        "{\"revision\":3,\"title\":\"Meet Alex\",\"completion\":\"\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage.stage.completion").doesNotExist());
        expectProblem(
                        send(
                                put(DRAFT + "/stages/s1-meet-alex"),
                                "{\"revision\":1,\"title\":\"Stale\"}"),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.current.revision").value(4));
        expectProblem(
                send(put(DRAFT + "/stages/nao-existe"), "{\"revision\":1,\"title\":\"X\"}"),
                404,
                "STAGE_NOT_FOUND");
    }

    @Test
    void reorderingNeedsAnExactPermutation() throws Exception {
        importDraft().andExpect(status().isCreated());
        for (String stages :
                List.of(
                        "[\"s1-meet-alex\"]",
                        "[\"s1-meet-alex\",\"s1-meet-alex\"]",
                        "[\"s1-meet-alex\",\"s2-where-from\",\"s3-other\"]",
                        "[\"s1-meet-alex\",\"s3-other\"]")) {
            expectProblem(
                    send(put(DRAFT + "/stage-order"), "{\"revision\":1,\"stages\":" + stages + "}"),
                    422,
                    "STAGE_ORDER_MISMATCH");
        }
        send(
                        put(DRAFT + "/stage-order"),
                        "{\"revision\":1,\"stages\":[\"s2-where-from\",\"s1-meet-alex\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.stages[0]").value("s2-where-from"))
                .andExpect(jsonPath("$.data.stages[0].stageKey").value("s2-where-from"))
                .andExpect(jsonPath("$.data.revision").value(2));
        expectProblem(
                send(
                        put(DRAFT + "/stage-order"),
                        "{\"revision\":1,\"stages\":[\"s1-meet-alex\",\"s2-where-from\"]}"),
                409,
                "DRAFT_CONFLICT");
    }

    @Test
    void removingAStageTakesItsActivities() throws Exception {
        importDraft().andExpect(status().isCreated());
        int before = this.store.entries.size();
        expectProblem(
                        asSession(
                                delete(DRAFT + "/stages/s1-meet-alex").param("revision", "2"),
                                token(Role.CONTENT_CREATOR)),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.revision").value(1));
        assertThat(this.store.entries).hasSize(before);

        asSession(
                        delete(DRAFT + "/stages/s1-meet-alex").param("revision", "1"),
                        token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removedActivities").value(10))
                .andExpect(jsonPath("$.data.unitRevision").value(2));
        assertThat(this.store.entries).hasSize(before - 11);
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(jsonPath("$.data.unit.stages.length()").value(1))
                .andExpect(jsonPath("$.data.unit.stages[0]").value("s2-where-from"));
        expectProblem(
                asSession(
                        delete(DRAFT + "/stages/s1-meet-alex").param("revision", "1"),
                        token(Role.CONTENT_CREATOR)),
                404,
                "STAGE_NOT_FOUND");
        expectProblem(
                asSession(delete(DRAFT + "/stages/s2-where-from"), token(Role.CONTENT_CREATOR)),
                400,
                "VALIDATION_FAILED");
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
            for (MockHttpServletRequestBuilder request : unitAndStageRoutes()) {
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
