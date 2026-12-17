package com.fluveny.fluveny_backend.learning.preview;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.publication.UnitPointer;
import com.fluveny.fluveny_backend.content.publication.UnitPointerStore;
import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Base dos testes da prévia da equipe (história 4.4), sem Mongo: {@code users}, {@code sessions} e
 * {@code events} em memória ({@link InMemoryAccounts}), e {@code unit_versions} e {@code
 * unit_pointers} também ({@link InMemoryContent}). O conteúdo entra pelo mesmo {@link
 * PublishUnitVersion} da rota admin: a fixture {@code unit-1} publicada (uma hora antes) e uma
 * candidata ({@code publish=false}) com a Leitura {@code s2-note} e as Lacunas {@code
 * s1-complete-gaps} (variante de pronome e {@code personalized} com {@code avatar.hair}) no fim do
 * Estágio 2.
 */
abstract class PreviewTestSupport {

    static final String BASE = "/api/v1/admin/preview";

    static final String UNITS = BASE + "/units";

    static final Instant PUBLISHED_AT = Instant.parse("2026-12-01T12:00:00Z");

    static final Instant CANDIDATE_AT = Instant.parse("2026-12-01T13:00:00Z");

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired MockMvc mvc;

    @Autowired PublishUnitVersion publisher;

    @Autowired InMemoryAccounts accounts;

    @Autowired InMemoryContent content;

    @Autowired UserStore users;

    @Autowired Sessions sessions;

    String publishedId;

    String candidateId;

    /** A sessão de um Criador de Conteúdo ativo. */
    String creator;

    @BeforeEach
    void setUpPreview() throws Exception {
        this.accounts.clear();
        this.content.clear();
        this.publishedId =
                this.publisher.publish("unit-1", validBundle(), true, TypeCheck.SKIP).versionId();
        this.candidateId =
                this.publisher
                        .publish("unit-1", candidateBundle(), false, TypeCheck.SKIP)
                        .versionId();
        this.content.createdAt(this.publishedId, PUBLISHED_AT);
        this.content.createdAt(this.candidateId, CANDIDATE_AT);
        this.creator = session(Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
    }

    static ObjectNode validBundle() throws Exception {
        Path root =
                Path.of(PreviewTestSupport.class.getResource("/content-fixtures/valid").toURI());
        return UnitBundle.fromDirectory(root.resolve("units/unit-1"), root.resolve("media.json"));
    }

    /**
     * A fixture com a Leitura {@code s2-note} e as Lacunas {@code s1-complete-gaps} no fim do
     * Estágio 2: outro hash.
     */
    static ObjectNode candidateBundle() throws Exception {
        ObjectNode bundle = validBundle();
        JsonNode reading =
                MAPPER.readTree(
                        PreviewTestSupport.class.getResourceAsStream(
                                "/content-fixtures/activities/reading-activity-minimal.json"));
        ObjectNode gaps =
                (ObjectNode)
                        MAPPER.readTree(
                                PreviewTestSupport.class.getResourceAsStream(
                                        "/content-fixtures/activities/gaps-activity-full.json"));
        // Sem o {@code whenLikes: coffee}: a fixture da Unidade não tem Swipe com esse item.
        ((ArrayNode) gaps.at("/items/2/personalized")).remove(1);
        ((ArrayNode) bundle.get("stages").get(1).get("activities"))
                .add(reading)
                .add(gaps)
                .add(pronounBuild());
        return bundle;
    }

    /**
     * O Montar Frase {@code s2-build-pronoun}: o bloco do sujeito tem variante de pronome, e o
     * verbo vem em dois blocos ({@code is}, {@code are}). "He is happy." só vale com HE ou SHE.
     */
    static ObjectNode pronounBuild() {
        ObjectNode build = MAPPER.createObjectNode();
        build.put("activityKey", "s2-build-pronoun");
        build.put("type", "build");
        build.put("title", "Build a Sentence");
        ArrayNode blocks = build.putArray("blocks");
        ObjectNode subject = blocks.addObject().put("blockKey", "subject");
        subject.putObject("text").put("he", "He").put("she", "She").put("they", "They");
        blocks.addObject().put("blockKey", "is").put("text", "is");
        blocks.addObject().put("blockKey", "are").put("text", "are");
        blocks.addObject().put("blockKey", "happy").put("text", "happy");
        build.put("leftOver", 1);
        build.putArray("accepted")
                .addObject()
                .put("he", "He is happy.")
                .put("she", "She is happy.")
                .put("they", "They are happy.");
        build.put("justification", "The verb follows the pronoun.");
        build.put("xp", 10);
        return build;
    }

    /** Uma conta com o papel e o status, e a sessão dela. */
    String session(Role role, AccountStatus status) {
        boolean student = role == Role.STUDENT;
        String id =
                this.users
                        .insert(
                                new User(
                                        null,
                                        role.name().toLowerCase()
                                                + "."
                                                + UUID.randomUUID()
                                                + "@example.com",
                                        "$2a$10$naoUsadoNestesTestes",
                                        student ? LocalDate.of(1995, 5, 20) : null,
                                        role,
                                        AccountStatus.ACTIVE,
                                        student ? UUID.randomUUID() : null,
                                        "Bia",
                                        null,
                                        student ? "0.1" : null,
                                        student ? "0.2" : null,
                                        student ? PUBLISHED_AT : null,
                                        PUBLISHED_AT,
                                        PUBLISHED_AT,
                                        null,
                                        null))
                        .orElseThrow();
        String token = this.sessions.create(id, role).token();
        if (status != AccountStatus.ACTIVE) {
            User user = this.accounts.users.get(id);
            this.accounts.replace(
                    new User(
                            user.id(),
                            user.email(),
                            user.passwordHash(),
                            user.birthDate(),
                            user.role(),
                            status,
                            user.metricsId(),
                            user.name(),
                            user.pronounSet(),
                            user.termsVersion(),
                            user.privacyVersion(),
                            user.termsAcceptedAt(),
                            user.createdAt(),
                            user.emailVerifiedAt(),
                            user.pendingEmail(),
                            user.deletionRequestedAt()));
        }
        return token;
    }

    static String versionPath(String versionId) {
        return BASE + "/versions/" + versionId;
    }

    static String attemptsPath(String versionId) {
        return versionPath(versionId) + "/attempts";
    }

    /** A requisição com a sessão do navegador (cookie) e o {@code X-Fluveny-Client}. */
    static MockHttpServletRequestBuilder asStaff(
            MockHttpServletRequestBuilder request, String token) {
        return request.cookie(new Cookie("fluveny_session", token))
                .header("X-Fluveny-Client", "web");
    }

    ResultActions attempt(String versionId, JsonNode body) throws Exception {
        return attempt(versionId, body, this.creator);
    }

    ResultActions attempt(String versionId, JsonNode body, String token) throws Exception {
        MockHttpServletRequestBuilder request =
                post(attemptsPath(versionId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString());
        return this.mvc.perform((token == null) ? request : asStaff(request, token));
    }

    /** Uma resposta da Escolha {@code s1-greetings}: pares {@code itemKey, optionKey}. */
    static ObjectNode choice(String activityKey, String... pairs) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", activityKey);
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "choice");
        ArrayNode items = answer.putArray("items");
        for (int i = 0; i < pairs.length; i += 2) {
            items.addObject().put("itemKey", pairs[i]).put("optionKey", pairs[i + 1]);
        }
        return body;
    }

    static ObjectNode allRight() {
        return choice(
                "s1-greetings",
                "s1-greetings-hello",
                "nice-to-meet-you-too",
                "s1-greetings-pronoun",
                "yes");
    }

    static JsonNode json(ResultActions result) throws Exception {
        return MAPPER.readTree(
                result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    /** {@code unit_versions} e {@code unit_pointers} em memória. */
    @TestConfiguration(proxyBeanMethods = false)
    static class InMemoryContent {

        private final Map<String, UnitVersion> versions = new ConcurrentHashMap<>();

        private final Map<String, UnitPointer> pointers = new ConcurrentHashMap<>();

        /** Os ids lidos com o documento ({@code findById} e {@code findAllById}), na ordem. */
        final List<String> reads = new java.util.concurrent.CopyOnWriteArrayList<>();

        void clear() {
            this.versions.clear();
            this.pointers.clear();
            this.reads.clear();
        }

        /** Grava uma versão direto, sem a publicação (um documento ilegível, por exemplo). */
        void put(UnitVersion version) {
            this.versions.put(version.id(), version);
        }

        /** Move o ponteiro {@code published} direto. */
        void point(String unitKey, String versionId) {
            this.pointers.put(unitKey, new UnitPointer(unitKey, versionId, PUBLISHED_AT));
        }

        /** Troca o {@code createdAt} gravado (a publicação usa o relógio do sistema). */
        void createdAt(String id, Instant createdAt) {
            UnitVersion version = this.versions.get(id);
            this.versions.put(
                    id,
                    new UnitVersion(
                            version.id(),
                            version.unitKey(),
                            version.schemaVersion(),
                            version.order(),
                            version.canonicalJson(),
                            createdAt));
        }

        @Bean
        @Primary
        UnitVersionStore inMemoryVersions() {
            return new UnitVersionStore() {
                @Override
                public boolean insertIfAbsent(UnitVersion version) {
                    return InMemoryContent.this.versions.putIfAbsent(version.id(), version) == null;
                }

                @Override
                public boolean approveIfAbsent(String id, VersionApproval approval) {
                    return false;
                }

                @Override
                public Optional<UnitVersion> findById(String id) {
                    InMemoryContent.this.reads.add(id);
                    return Optional.ofNullable(InMemoryContent.this.versions.get(id));
                }

                @Override
                public List<UnitVersion> findAllById(Collection<String> ids) {
                    InMemoryContent.this.reads.addAll(ids);
                    return ids.stream()
                            .map(InMemoryContent.this.versions::get)
                            .filter(java.util.Objects::nonNull)
                            .toList();
                }

                @Override
                public List<UnitVersion> findByUnit(String unitKey) {
                    return InMemoryContent.this.versions.values().stream()
                            .filter(version -> version.unitKey().equals(unitKey))
                            .toList();
                }

                @Override
                public List<UnitVersionMeta> findAllMeta() {
                    return InMemoryContent.this.versions.values().stream()
                            .map(version ->
                                    new UnitVersionMeta(
                                            version.id(),
                                            version.unitKey(),
                                            version.order(),
                                            version.createdAt()))
                            .sorted(
                                    Comparator.comparing(UnitVersionMeta::unitKey)
                                            .thenComparing(
                                                    UnitVersionMeta::createdAt,
                                                    Comparator.reverseOrder())
                                            .thenComparing(UnitVersionMeta::id))
                            .toList();
                }
            };
        }

        @Bean
        @Primary
        UnitPointerStore inMemoryPointers() {
            return new UnitPointerStore() {
                @Override
                public void move(String unitKey, String versionId, Instant now) {
                    InMemoryContent.this.pointers.put(
                            unitKey, new UnitPointer(unitKey, versionId, now));
                }

                @Override
                public Optional<UnitPointer> findById(String unitKey) {
                    return Optional.ofNullable(InMemoryContent.this.pointers.get(unitKey));
                }

                @Override
                public List<UnitPointer> findAll() {
                    return List.copyOf(InMemoryContent.this.pointers.values());
                }
            };
        }
    }
}
