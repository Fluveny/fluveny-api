package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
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
import com.fluveny.fluveny_backend.content.DraftRoutesTest.InMemoryDraftStore;
import com.fluveny.fluveny_backend.content.DraftRoutesTest.InMemoryVersions;
import com.fluveny.fluveny_backend.content.publication.CanonicalJson;
import com.fluveny.fluveny_backend.content.publication.UnitPointer;
import com.fluveny.fluveny_backend.content.publication.UnitPointerStore;
import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.meta.MetaProperties;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gerar, aprovar, publicar e promover versões (história 8.9), sem Mongo: a matriz de autorização
 * das rotas novas, a marca de Aprovador de conteúdo lida da conta a cada requisição, a aprovação
 * append-only que não muda o JSON canônico, o ponteiro só para versão aprovada e a importação que
 * confere hash e aprovação. A escrita condicional contra o Mongo fica no {@link ContentDraftIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, VersionRoutesTest.Stores.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.content.drafts-enabled=true",
            "fluveny.app.min-version=0.4.0"
        })
class VersionRoutesTest {

    static final String TOKEN = UUID.randomUUID().toString();

    private static final String VERSIONS = "/api/v1/admin/content/drafts/unit-1/versions";

    private static final String IMPORT_DRAFT = "/api/v1/admin/content/units/unit-1/draft";

    private static final String UNIT_VERSIONS = "/api/v1/admin/content/units/unit-1/versions";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @DynamicPropertySource
    static void tokenHash(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
    }

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    @Autowired private InMemoryDraftStore drafts;

    @Autowired private InMemoryVersions versions;

    @Autowired private InMemoryPointers pointers;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.drafts.entries.clear();
        this.drafts.calls.set(0);
        this.versions.versions.clear();
        this.pointers.pointers.clear();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stores {

        @Bean
        @Primary
        InMemoryDraftStore versionTestDrafts() {
            return new InMemoryDraftStore();
        }

        @Bean
        @Primary
        InMemoryVersions versionTestVersions() {
            return new InMemoryVersions();
        }

        @Bean
        @Primary
        InMemoryPointers versionTestPointers() {
            return new InMemoryPointers();
        }
    }

    /** {@code unit_pointers} em memória. */
    static class InMemoryPointers implements UnitPointerStore {

        final Map<String, UnitPointer> pointers = new ConcurrentHashMap<>();

        @Override
        public void move(String unitKey, String versionId, Instant now) {
            this.pointers.put(unitKey, new UnitPointer(unitKey, versionId, now));
        }

        @Override
        public Optional<UnitPointer> findById(String unitKey) {
            return Optional.ofNullable(this.pointers.get(unitKey));
        }

        @Override
        public List<UnitPointer> findAll() {
            return List.copyOf(this.pointers.values());
        }
    }

    private String account(Role role, String name, boolean approver) {
        boolean student = role == Role.STUDENT;
        Instant now = Instant.now();
        User user =
                new User(
                        null,
                        role.name().toLowerCase() + "." + UUID.randomUUID() + "@example.com",
                        "hash",
                        student ? LocalDate.of(1995, 5, 20) : null,
                        role,
                        AccountStatus.ACTIVE,
                        student ? UUID.randomUUID() : null,
                        name,
                        null,
                        student ? "0.1" : null,
                        student ? "0.2" : null,
                        student ? now : null,
                        now,
                        now,
                        null,
                        null,
                        null,
                        null,
                        null,
                        approver);
        return this.users.insert(user).orElseThrow();
    }

    private String token(Role role, boolean approver) {
        return this.sessions.create(account(role, "Ana", approver), role).token();
    }

    private ResultActions as(MockHttpServletRequestBuilder request, String token) throws Exception {
        return this.mvc.perform(
                request.cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web"));
    }

    private ResultActions deploy(MockHttpServletRequestBuilder request) throws Exception {
        return this.mvc.perform(request.header("Authorization", "Bearer " + TOKEN));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    private void importDraft() throws Exception {
        deploy(
                        post(IMPORT_DRAFT)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(DraftRoutesTest.validBundle().toString()))
                .andExpect(status().isCreated());
    }

    private static MockHttpServletRequestBuilder generate(long revision, String draftToken) {
        return post(VERSIONS)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        MAPPER.createObjectNode()
                                .put("draftRevision", revision)
                                .put("draftToken", draftToken)
                                .toString());
    }

    /** O {@code draftToken} atual, lido pela rota do rascunho. */
    private String draftToken() throws Exception {
        String body =
                as(get("/api/v1/admin/content/drafts/unit-1"), token(Role.CONTENT_CREATOR, false))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return MAPPER.readTree(body).path("data").path("draftToken").asString();
    }

    /** A geração com o token atual. */
    private MockHttpServletRequestBuilder generateNow(long revision) throws Exception {
        return generate(revision, draftToken());
    }

    private String generated(String token) throws Exception {
        String body =
                as(generateNow(1), token)
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return MAPPER.readTree(body).path("data").path("versionId").asString();
    }

    @Test
    void generatingTheCleanDraftStoresACandidateWithTheAuthorAndTheSameHash() throws Exception {
        importDraft();
        String creator = account(Role.CONTENT_CREATOR, "Ana", false);
        String token = this.sessions.create(creator, Role.CONTENT_CREATOR).token();

        String versionId = generated(token);

        ObjectNode bundle = DraftRoutesTest.validBundle();
        assertThat(versionId).isEqualTo(CanonicalJson.sha256Id(CanonicalJson.of(bundle)));
        UnitVersion stored = this.versions.versions.get(versionId);
        assertThat(stored.createdBy().id()).isEqualTo(creator);
        assertThat(stored.createdBy().name()).isEqualTo("Ana");
        assertThat(stored.approval()).isNull();
        // Candidata: o ponteiro não se move.
        assertThat(this.pointers.pointers).isEmpty();

        as(get(VERSIONS), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].versionId").value(versionId))
                .andExpect(jsonPath("$.data[0].createdBy.id").value(creator))
                .andExpect(jsonPath("$.data[0].createdBy.name").value("Ana"))
                .andExpect(jsonPath("$.data[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].approval").isEmpty())
                .andExpect(jsonPath("$.data[0].published").value(false));
    }

    @Test
    void generatingTheSameContentAgainIs200WithoutRewritingTheAuthor() throws Exception {
        importDraft();
        String first = account(Role.CONTENT_CREATOR, "Ana", false);
        String versionId = generated(this.sessions.create(first, Role.CONTENT_CREATOR).token());

        as(generateNow(1), token(Role.ADMIN, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(versionId))
                .andExpect(jsonPath("$.data.created").value(false));

        assertThat(this.versions.versions).hasSize(1);
        assertThat(this.versions.versions.get(versionId).createdBy().id()).isEqualTo(first);
    }

    @Test
    void aDraftWithProblemsIs422WithTheListAndNothingIsStored() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, false);
        ObjectNode activity =
                (ObjectNode)
                        DraftRoutesTest.validBundle()
                                .get("stages")
                                .get(0)
                                .get("activities")
                                .get(0)
                                .deepCopy();
        ((ObjectNode) activity.get("items").get(0)).remove("correctOptionKey");
        ObjectNode body = MAPPER.createObjectNode().put("revision", 1);
        body.set("activity", activity);
        as(
                        put("/api/v1/admin/content/drafts/unit-1/activities/s1-greetings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body.toString()),
                        token)
                .andExpect(status().isOk());

        expectProblem(as(generateNow(1), token), 422, "DRAFT_HAS_PROBLEMS")
                .andExpect(jsonPath("$.problems").isNotEmpty())
                .andExpect(jsonPath("$.problems[0].rule").isNotEmpty());
        assertThat(this.versions.versions).isEmpty();
    }

    @Test
    void aStaleDraftRevisionIs409() throws Exception {
        importDraft();
        expectProblem(
                as(generateNow(7), token(Role.CONTENT_CREATOR, false)), 409, "DRAFT_CONFLICT");
        assertThat(this.versions.versions).isEmpty();
    }

    /** Um Estágio ou Atividade editado depois da leitura muda o token: 409, nada gravado. */
    @Test
    void aStaleDraftTokenAfterAnActivityEditIs409() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, false);
        String stale = draftToken();
        ObjectNode activity =
                (ObjectNode)
                        DraftRoutesTest.validBundle()
                                .get("stages")
                                .get(0)
                                .get("activities")
                                .get(0)
                                .deepCopy();
        activity.put("prompt", "Pick one, please.");
        ObjectNode body = MAPPER.createObjectNode().put("revision", 1);
        body.set("activity", activity);
        as(
                        put("/api/v1/admin/content/drafts/unit-1/activities/s1-greetings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body.toString()),
                        token)
                .andExpect(status().isOk());

        // A revisão da Unidade não mudou; só o token denuncia a Atividade nova.
        expectProblem(as(generate(1, stale), token), 409, "DRAFT_CONFLICT");
        assertThat(this.versions.versions).isEmpty();
        assertThat(draftToken()).isNotEqualTo(stale);
        as(generateNow(1), token).andExpect(status().isCreated());
    }

    @Test
    void generatingNeedsTheDraftToken() throws Exception {
        importDraft();
        as(
                        post(VERSIONS)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"draftRevision\":1}"),
                        token(Role.CONTENT_CREATOR, false))
                .andExpect(status().isBadRequest());
        assertThat(this.versions.versions).isEmpty();
    }

    /** A lista: a mais recente primeiro, a sem data (e sem autor) por último. */
    @Test
    void theListIsNewestFirstWithUndatedLast() throws Exception {
        Instant base = Instant.parse("2026-12-01T10:00:00Z");
        String oldest = "sha256:" + "1".repeat(64);
        String newest = "sha256:" + "2".repeat(64);
        String middle = "sha256:" + "3".repeat(64);
        String undated = "sha256:" + "0".repeat(64);
        for (Map.Entry<String, Instant> entry :
                Map.of(oldest, base, newest, base.plusSeconds(120), middle, base.plusSeconds(60))
                        .entrySet()) {
            this.versions.versions.put(
                    entry.getKey(),
                    new UnitVersion(entry.getKey(), "unit-1", 1, 1, "{}", entry.getValue()));
        }
        this.versions.versions.put(
                undated, new UnitVersion(undated, "unit-1", 1, 1, "{}", null, null, null));

        as(get(VERSIONS), token(Role.CONTENT_CREATOR, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].versionId").value(newest))
                .andExpect(jsonPath("$.data[1].versionId").value(middle))
                .andExpect(jsonPath("$.data[2].versionId").value(oldest))
                .andExpect(jsonPath("$.data[3].versionId").value(undated))
                .andExpect(jsonPath("$.data[3].createdBy").doesNotExist());
    }

    @Test
    void onlyAnApproverApprovesAndTheMarkCountsOnTheNextRequest() throws Exception {
        importDraft();
        String creator = account(Role.CONTENT_CREATOR, "Ana", false);
        String token = this.sessions.create(creator, Role.CONTENT_CREATOR).token();
        String versionId = generated(token);
        String approve = VERSIONS + "/" + versionId + "/approve";

        expectProblem(as(post(approve), token), 403, "CONTENT_APPROVER_REQUIRED");
        assertThat(this.versions.versions.get(versionId).approval()).isNull();

        // O Administrador marca; a mesma sessão aprova na próxima requisição.
        as(
                        put("/api/v1/team/accounts/" + creator + "/content-approver")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"contentApprover\":true}"),
                        token(Role.ADMIN, false))
                .andExpect(status().isNoContent());
        as(get("/api/v1/staff/me"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentApprover").value(true));

        String canonical = this.versions.versions.get(versionId).canonicalJson();
        as(post(approve), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedBy.id").value(creator))
                .andExpect(jsonPath("$.data.approvedBy.name").value("Ana"))
                .andExpect(jsonPath("$.data.approvedAt").isNotEmpty());
        UnitVersion approved = this.versions.versions.get(versionId);
        // O JSON canônico e o hash não mudam com a aprovação.
        assertThat(approved.canonicalJson()).isEqualTo(canonical);
        assertThat(CanonicalJson.sha256Id(approved.canonicalJson())).isEqualTo(versionId);

        // Aprovar de novo (outra Aprovadora): 200 com a aprovação gravada, que não muda.
        as(post(approve), token(Role.ADMIN, true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedBy.id").value(creator));
        assertThat(this.versions.versions.get(versionId).approval()).isEqualTo(approved.approval());

        as(get(VERSIONS), token)
                .andExpect(jsonPath("$.data[0].approval.approvedBy.id").value(creator));
    }

    @Test
    void anUnknownVersionOrOneOfAnotherUnitIs404() throws Exception {
        String token = token(Role.CONTENT_CREATOR, true);
        String unknown = "sha256:" + "a".repeat(64);
        expectProblem(
                as(post(VERSIONS + "/" + unknown + "/approve"), token),
                404,
                "UNIT_VERSION_NOT_FOUND");
        this.versions.insertIfAbsent(new UnitVersion(unknown, "unit-2", 1, 2, "{}", Instant.now()));
        expectProblem(
                as(post(VERSIONS + "/" + unknown + "/approve"), token),
                404,
                "UNIT_VERSION_NOT_FOUND");
        expectProblem(as(post(VERSIONS + "/abc/approve"), token), 400, "INVALID_ID");
    }

    @Test
    void publishingMovesThePointerOnlyForAnApprovedVersion() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, true);
        String versionId = generated(token);
        String publish = VERSIONS + "/" + versionId + "/publish";

        expectProblem(as(post(publish), token), 409, "VERSION_NOT_APPROVED");
        assertThat(this.pointers.pointers).isEmpty();

        expectProblem(
                as(post(publish), token(Role.CONTENT_CREATOR, false)),
                403,
                "CONTENT_APPROVER_REQUIRED");

        as(post(VERSIONS + "/" + versionId + "/approve"), token).andExpect(status().isOk());
        as(post(publish), token).andExpect(status().isNoContent());

        assertThat(this.pointers.pointers.get("unit-1").publishedVersionId()).isEqualTo(versionId);
        // O aluno vê a versão.
        this.mvc
                .perform(get("/api/v1/units/unit-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(versionId));
        as(get(VERSIONS), token).andExpect(jsonPath("$.data[0].published").value(true));
    }

    @Test
    void theExportNeedsAnApprovedVersion() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, true);
        String versionId = generated(token);
        String export = UNIT_VERSIONS + "/" + versionId + "/export";

        expectProblem(deploy(get(export)), 409, "VERSION_NOT_APPROVED");
        as(post(VERSIONS + "/" + versionId + "/approve"), token).andExpect(status().isOk());

        deploy(get(export))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(versionId))
                .andExpect(
                        jsonPath("$.data.canonicalJson")
                                .value(this.versions.versions.get(versionId).canonicalJson()))
                .andExpect(jsonPath("$.data.approval.approvedBy.name").value("Ana"));
    }

    /** A promoção: o que sai da homologação entra na produção, que recalcula o hash. */
    @Test
    void theImportChecksTheHashAndTheApprovalThenPublishes() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, true);
        String versionId = generated(token);
        as(post(VERSIONS + "/" + versionId + "/approve"), token).andExpect(status().isOk());
        JsonNode exported =
                MAPPER.readTree(
                                deploy(get(UNIT_VERSIONS + "/" + versionId + "/export"))
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("data");
        UnitVersion homolog = this.versions.versions.get(versionId);
        // A produção começa sem a versão.
        this.versions.versions.clear();

        ObjectNode tampered = (ObjectNode) exported.deepCopy();
        tampered.put(
                "canonicalJson",
                exported.path("canonicalJson").asString().replace("Unit 1: Hello!", "Unit 1!"));
        expectProblem(importVersion(tampered), 422, "VERSION_HASH_MISMATCH");

        ObjectNode unapproved = (ObjectNode) exported.deepCopy();
        unapproved.putNull("approval");
        expectProblem(importVersion(unapproved), 422, "VERSION_NOT_APPROVED");
        assertThat(this.versions.versions).isEmpty();
        assertThat(this.pointers.pointers).isEmpty();

        importVersion(exported.deepCopy()).andExpect(status().isNoContent());
        UnitVersion production = this.versions.versions.get(versionId);
        assertThat(production.canonicalJson()).isEqualTo(homolog.canonicalJson());
        assertThat(production.approval()).isEqualTo(homolog.approval());
        assertThat(this.pointers.pointers.get("unit-1").publishedVersionId()).isEqualTo(versionId);

        // Repetir reaproveita a versão: 204, nada muda.
        importVersion(exported.deepCopy()).andExpect(status().isNoContent());
        assertThat(this.versions.versions).hasSize(1);
    }

    @Test
    void theImportApprovesAnExistingUnapprovedVersionWithTheSameHash() throws Exception {
        importDraft();
        String token = token(Role.CONTENT_CREATOR, true);
        String versionId = generated(token);
        as(post(VERSIONS + "/" + versionId + "/approve"), token).andExpect(status().isOk());
        JsonNode exported =
                MAPPER.readTree(
                                deploy(get(UNIT_VERSIONS + "/" + versionId + "/export"))
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("data");
        UnitVersion homolog = this.versions.versions.get(versionId);
        // Na produção, a versão já existe pelo job antigo, sem aprovação.
        this.versions.versions.put(
                versionId,
                new UnitVersion(
                        versionId,
                        "unit-1",
                        homolog.schemaVersion(),
                        homolog.order(),
                        homolog.canonicalJson(),
                        homolog.createdAt()));

        importVersion(exported.deepCopy()).andExpect(status().isNoContent());
        assertThat(this.versions.versions.get(versionId).approval()).isEqualTo(homolog.approval());
    }

    /** O corpo da importação de um pacote qualquer, com o hash do canônico dado. */
    private static ObjectNode importBody(String canonicalJson, String versionId) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("canonicalJson", canonicalJson);
        body.put("versionId", versionId);
        ObjectNode approval = body.putObject("approval");
        approval.putObject("approvedBy").put("id", "u1").put("name", "Ana");
        approval.put("approvedAt", "2026-12-01T10:00:00Z");
        return body;
    }

    private static ObjectNode importBody(JsonNode bundle) {
        String canonical = CanonicalJson.of(bundle);
        return importBody(canonical, CanonicalJson.sha256Id(canonical));
    }

    @Test
    void theImportRefusesAHashOfANonCanonicalJson() throws Exception {
        String canonical = CanonicalJson.of(DraftRoutesTest.validBundle());
        String spaced = canonical.replaceFirst("\\{", "{ ");
        expectProblem(
                importVersion(importBody(spaced, CanonicalJson.sha256Id(spaced))),
                422,
                "VERSION_HASH_MISMATCH");
        assertThat(this.versions.versions).isEmpty();
        assertThat(this.pointers.pointers).isEmpty();
    }

    @Test
    void theImportValidatesTheContentAndTheUnitKey() throws Exception {
        ObjectNode broken = DraftRoutesTest.validBundle();
        ((ObjectNode) broken.get("stages").get(0).get("activities").get(0).get("items").get(0))
                .remove("correctOptionKey");
        expectProblem(importVersion(importBody(broken)), 422, "INVALID_CONTENT")
                .andExpect(jsonPath("$.errors").isNotEmpty());

        expectProblem(
                deploy(
                        post("/api/v1/admin/content/units/unit-2/versions/import")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(importBody(DraftRoutesTest.validBundle()).toString())),
                422,
                "UNIT_KEY_MISMATCH");
        assertThat(this.versions.versions).isEmpty();
        assertThat(this.pointers.pointers).isEmpty();
    }

    @Test
    void theSameHashStoredUnderAnotherUnitIs404() throws Exception {
        ObjectNode body = importBody(DraftRoutesTest.validBundle());
        String versionId = body.path("versionId").asString();
        this.versions.versions.put(
                versionId,
                new UnitVersion(
                        versionId,
                        "unit-2",
                        1,
                        1,
                        body.path("canonicalJson").asString(),
                        Instant.now()));
        expectProblem(importVersion(body), 404, "UNIT_VERSION_NOT_FOUND");
        assertThat(this.pointers.pointers).isEmpty();
    }

    @Test
    void theImportBodyIsClosedAndNeedsACompleteApproval() throws Exception {
        ObjectNode unknown = importBody(DraftRoutesTest.validBundle());
        unknown.put("extra", true);
        importVersion(unknown).andExpect(status().isBadRequest());

        ObjectNode noName = importBody(DraftRoutesTest.validBundle());
        ((ObjectNode) noName.path("approval").path("approvedBy")).remove("name");
        expectProblem(importVersion(noName), 422, "VERSION_NOT_APPROVED");

        ObjectNode noId = importBody(DraftRoutesTest.validBundle());
        ((ObjectNode) noId.path("approval").path("approvedBy")).remove("id");
        expectProblem(importVersion(noId), 422, "VERSION_NOT_APPROVED");

        ObjectNode noDate = importBody(DraftRoutesTest.validBundle());
        ((ObjectNode) noDate.path("approval")).remove("approvedAt");
        expectProblem(importVersion(noDate), 422, "VERSION_NOT_APPROVED");

        ObjectNode future = importBody(DraftRoutesTest.validBundle());
        ((ObjectNode) future.path("approval"))
                .put("approvedAt", Instant.now().plusSeconds(600).toString());
        expectProblem(importVersion(future), 422, "VERSION_NOT_APPROVED");

        assertThat(this.versions.versions).isEmpty();
        assertThat(this.pointers.pointers).isEmpty();

        // Até 5 minutos à frente (relógios fora de sincronia) passa.
        ObjectNode skewed = importBody(DraftRoutesTest.validBundle());
        ((ObjectNode) skewed.path("approval"))
                .put("approvedAt", Instant.now().plusSeconds(60).toString());
        importVersion(skewed).andExpect(status().isNoContent());
    }

    private ResultActions importVersion(JsonNode body) throws Exception {
        return deploy(
                post(UNIT_VERSIONS + "/import")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()));
    }

    @Test
    void theAuthorizationMatrix() throws Exception {
        String unknown = "sha256:" + "b".repeat(64);
        List<MockHttpServletRequestBuilder> team =
                List.of(
                        generate(1, "x"),
                        get(VERSIONS),
                        post(VERSIONS + "/" + unknown + "/approve"),
                        post(VERSIONS + "/" + unknown + "/publish"));
        String student = token(Role.STUDENT, false);
        for (MockHttpServletRequestBuilder request : team) {
            expectProblem(this.mvc.perform(request), 401, "UNAUTHENTICATED");
            expectProblem(as(request, student), 403, "ACCESS_DENIED");
            expectProblem(deploy(request), 403, "ACCESS_DENIED");
        }
        List<MockHttpServletRequestBuilder> deployOnly =
                List.of(
                        get(UNIT_VERSIONS + "/" + unknown + "/export"),
                        post(UNIT_VERSIONS + "/import")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"));
        String approver = token(Role.ADMIN, true);
        for (MockHttpServletRequestBuilder request : deployOnly) {
            expectProblem(this.mvc.perform(request), 401, "UNAUTHENTICATED");
            expectProblem(as(request, student), 403, "ACCESS_DENIED");
            expectProblem(as(request, approver), 403, "ACCESS_DENIED");
        }
        // O Criador alcança a lista, mesmo sem a marca.
        as(get(VERSIONS), token(Role.CONTENT_CREATOR, false)).andExpect(status().isOk());
    }

    /**
     * A virada (história 8.10): fora dos perfis {@code local} e {@code test}, a publicação do
     * pacote do repositório responde {@code 404 BUNDLE_PUBLISH_DISABLED} com o token de deploy, sem
     * gravar nada; sem token, continua {@code 401}.
     */
    @Test
    void theRepositoryBundlePublishIsOffOutsideLocalAndTest() throws Exception {
        for (String query : List.of("", "?publish=false")) {
            MockHttpServletRequestBuilder request =
                    post(UNIT_VERSIONS + query)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(DraftRoutesTest.validBundle().toString());
            expectProblem(this.mvc.perform(request), 401, "UNAUTHENTICATED");
            expectProblem(deploy(request), 404, "BUNDLE_PUBLISH_DISABLED");
        }
        // O portão vem antes da leitura do corpo e dos parâmetros.
        expectProblem(
                deploy(
                        post(UNIT_VERSIONS)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{not json")),
                404,
                "BUNDLE_PUBLISH_DISABLED");
        expectProblem(
                deploy(
                        post(UNIT_VERSIONS + "?publish=abc")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")),
                404,
                "BUNDLE_PUBLISH_DISABLED");
        assertThat(this.versions.versions).isEmpty();
        assertThat(this.pointers.pointers).isEmpty();
    }

    @Nested
    @TestPropertySource(properties = "fluveny.content.drafts-enabled=false")
    class Disabled {

        @Test
        void theDraftVersionRoutesAre404ButThePromotionRoutesStay() throws Exception {
            String token = token(Role.ADMIN, true);
            String unknown = "sha256:" + "c".repeat(64);
            for (MockHttpServletRequestBuilder request :
                    List.of(
                            generate(1, "x"),
                            get(VERSIONS),
                            post(VERSIONS + "/" + unknown + "/approve"),
                            post(VERSIONS + "/" + unknown + "/publish"))) {
                expectProblem(as(request, token), 404, "DRAFTS_DISABLED");
            }
            assertThat(drafts.calls).hasValue(0);
            // Produção: a importação da promoção segue ligada.
            expectProblem(
                    deploy(get(UNIT_VERSIONS + "/" + unknown + "/export")),
                    404,
                    "UNIT_VERSION_NOT_FOUND");
        }

        @Test
        void theImportStillWorks() throws Exception {
            ObjectNode body = importBody(DraftRoutesTest.validBundle());
            importVersion(body).andExpect(status().isNoContent());
            assertThat(pointers.pointers.get("unit-1").publishedVersionId())
                    .isEqualTo(body.path("versionId").asString());
        }
    }

    /** O App mínimo mexido no meio do teste, para a compatibilidade de Tipo. */
    @Nested
    class MinVersion {

        @MockitoBean private MetaProperties meta;

        @BeforeEach
        void minimum() {
            when(this.meta.minVersion()).thenReturn("0.4.0");
        }

        @Test
        void generatingRefusesATypeAboveTheMinimumAndStoresNothing() throws Exception {
            importDraft();
            when(this.meta.minVersion()).thenReturn("0.0.1");
            expectProblem(
                            as(generateNow(1), token(Role.CONTENT_CREATOR, false)),
                            422,
                            "DRAFT_HAS_PROBLEMS")
                    .andExpect(jsonPath("$.problems[0].rule").value("UNSUPPORTED_ACTIVITY_TYPE"));
            assertThat(versions.versions).isEmpty();
        }

        @Test
        void publishingAfterTheMinimumRoseIs422AndThePointerStays() throws Exception {
            importDraft();
            String token = token(Role.CONTENT_CREATOR, true);
            String versionId = generated(token);
            as(post(VERSIONS + "/" + versionId + "/approve"), token).andExpect(status().isOk());
            when(this.meta.minVersion()).thenReturn("0.0.1");

            expectProblem(
                    as(post(VERSIONS + "/" + versionId + "/publish"), token),
                    422,
                    "UNSUPPORTED_ACTIVITY_TYPE");
            assertThat(pointers.pointers).isEmpty();
        }
    }
}
