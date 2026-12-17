package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.ActivityRemoval;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.StageRemoval;
import com.fluveny.fluveny_backend.content.media.MediaStorage;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSource;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSupport;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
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
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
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
            "fluveny.content.drafts-enabled=true",
            "fluveny.app.min-version=0.3.0"
        })
class DraftRoutesTest {

    static final String TOKEN = UUID.randomUUID().toString();

    private static final String LIST = "/api/v1/admin/content/drafts";

    private static final String DRAFT = LIST + "/unit-1";

    private static final String SAVE = DRAFT + "/activities/s1-greetings";

    private static final String STAGE = DRAFT + "/stages/s1-meet-alex";

    private static final String IMPORT = "/api/v1/admin/content/units/unit-1/draft";

    private static final String SCHEMA = "/api/v1/admin/content/schema";

    private static final String UNIT_CONTENT = DRAFT + "/unit-content";

    private static final String UNIT_FILE = "units/unit-1/unit.json";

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

    @Autowired private FakeMediaStorage media;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.store.entries.clear();
        this.store.calls.set(0);
        this.store.insertActivityMisses.set(0);
        this.store.stageChangesOnRemove.set(0);
        this.store.mediaUpdateMisses.set(0);
        this.versions.versions.clear();
        this.suffixes.reset();
        this.media.reset();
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

        @Bean
        @Primary
        FakeMediaStorage fakeMediaStorage() {
            return new FakeMediaStorage();
        }

        /**
         * Antes do source real (história 8.3): o Venn sem versão do App e o Swipe acima do mínimo
         * (0.3.0) não podem ser criados.
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        ActivityTypeSource draftTestTypes() {
            return () ->
                    List.of(
                            new ActivityTypeSupport("venn", null),
                            new ActivityTypeSupport("swipe", "0.4.0"));
        }
    }

    /** O bucket em memória (história 8.6): ligado por padrão, guarda cada objeto gravado. */
    static class FakeMediaStorage implements MediaStorage {

        static final String BASE = "https://media.example.com";

        record Stored(byte[] bytes, String contentType) {}

        final Map<String, Stored> objects = new ConcurrentHashMap<>();

        volatile boolean enabled = true;

        void reset() {
            this.objects.clear();
            this.enabled = true;
        }

        @Override
        public boolean enabled() {
            return this.enabled;
        }

        @Override
        public void put(String objectKey, byte[] bytes, String contentType) {
            this.objects.putIfAbsent(objectKey, new Stored(bytes, contentType));
        }

        @Override
        public String url(String objectKey) {
            return BASE + "/" + objectKey;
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
        public boolean approveIfAbsent(String id, VersionApproval approval) {
            boolean[] approved = new boolean[1];
            this.versions.computeIfPresent(
                    id,
                    (key, current) -> {
                        if (current.approval() != null) {
                            return current;
                        }
                        approved[0] = true;
                        return new UnitVersion(
                                current.id(),
                                current.unitKey(),
                                current.schemaVersion(),
                                current.order(),
                                current.canonicalJson(),
                                current.createdAt(),
                                current.createdBy(),
                                approval);
                    });
            return approved[0];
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

        /** Quantas vezes {@code updateMediaIfRevision} perde a corrida (sem gravar nada). */
        final AtomicInteger mediaUpdateMisses = new AtomicInteger();

        /** Quantas vezes {@code insertActivity} perde a corrida pelo Estágio (sem gravar nada). */
        final AtomicInteger insertActivityMisses = new AtomicInteger();

        /**
         * Quantas vezes {@code removeActivity} vê o Estágio mudar antes: acrescenta a chave {@code
         * other-<n>} ao Estágio (subindo a revisão) e não remove nada.
         */
        final AtomicInteger stageChangesOnRemove = new AtomicInteger();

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
        public synchronized Optional<UnitDraftEntry> updateMediaIfRevision(
                String id, long expectedRevision, String media, String updatedBy, Instant at) {
            this.calls.incrementAndGet();
            UnitDraftEntry current = this.entries.get(id);
            if (this.mediaUpdateMisses.getAndUpdate(n -> Math.max(0, n - 1)) > 0
                    || current == null
                    || current.kind() != DraftKind.UNIT
                    || current.revision() != expectedRevision) {
                return Optional.empty();
            }
            UnitDraftEntry saved =
                    new UnitDraftEntry(
                            current.unitKey(),
                            current.kind(),
                            current.key(),
                            current.json(),
                            media,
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
        public synchronized Optional<UnitDraftEntry> insertActivity(
                UnitDraftEntry activity,
                String stageKey,
                long stageRevision,
                String stageJson,
                String updatedBy,
                Instant at) {
            this.calls.incrementAndGet();
            String stageId = UnitDraftEntry.id(activity.unitKey(), DraftKind.STAGE, stageKey);
            if (this.insertActivityMisses.getAndUpdate(n -> Math.max(0, n - 1)) > 0
                    || this.entries.containsKey(activity.id())) {
                return Optional.empty();
            }
            Optional<UnitDraftEntry> stage =
                    updateIfRevision(stageId, stageRevision, stageJson, updatedBy, at);
            stage.ifPresent(ignored -> this.entries.put(activity.id(), activity));
            return stage;
        }

        @Override
        public synchronized ActivityRemoval removeActivity(
                String unitKey,
                String stageKey,
                String activityKey,
                long activityRevision,
                long stageRevision,
                String stageJson,
                String updatedBy,
                Instant at) {
            this.calls.incrementAndGet();
            String activityId = UnitDraftEntry.id(unitKey, DraftKind.ACTIVITY, activityKey);
            String stageId = UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey);
            UnitDraftEntry activity = this.entries.get(activityId);
            if (activity == null || activity.revision() != activityRevision) {
                return new ActivityRemoval(ActivityRemoval.Outcome.ACTIVITY_CHANGED, null);
            }
            UnitDraftEntry stage = this.entries.get(stageId);
            if (stage == null || stage.revision() != stageRevision) {
                return new ActivityRemoval(ActivityRemoval.Outcome.STAGE_CHANGED, null);
            }
            int change = this.stageChangesOnRemove.getAndUpdate(n -> Math.max(0, n - 1));
            if (change > 0) {
                ObjectNode changed = (ObjectNode) MAPPER.readTree(stage.json());
                ((ArrayNode) changed.get("activities")).add("other-" + change);
                updateIfRevision(stageId, stage.revision(), changed.toString(), "other", at);
                return new ActivityRemoval(ActivityRemoval.Outcome.STAGE_CHANGED, null);
            }
            this.entries.remove(activityId);
            UnitDraftEntry saved =
                    updateIfRevision(stageId, stageRevision, stageJson, updatedBy, at)
                            .orElseThrow();
            return new ActivityRemoval(ActivityRemoval.Outcome.REMOVED, saved);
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

    ResultActions asSession(AbstractMockHttpServletRequestBuilder<?> request, String token)
            throws Exception {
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

    /** As rotas da 8.3, com corpos válidos. */
    static List<MockHttpServletRequestBuilder> activityRoutes() {
        return List.of(
                post(STAGE + "/activities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"choice\"}"),
                put(STAGE + "/activity-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"activities\":[\"s1-greetings\"]}"),
                delete(STAGE + "/activities/s1-greetings").param("revision", "1"));
    }

    /** As rotas de apoio ao formulário da 8.4 e o envio de imagem da 8.6, com corpos válidos. */
    static List<AbstractMockHttpServletRequestBuilder<?>> editorRoutes() throws Exception {
        return List.of(
                get(SCHEMA),
                post(DRAFT + "/keys")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prefix\":\"item\"}"),
                upload(png(800, 600), Map.of("revision", "1", "alt", "A cat.")));
    }

    // --- Imagens (história 8.6) ---

    /** {@code POST .../media} em multipart, com o arquivo e os campos do formulário. */
    static MockMultipartHttpServletRequestBuilder upload(byte[] file, Map<String, String> fields) {
        MockMultipartHttpServletRequestBuilder request = multipart(DRAFT + "/media");
        if (file != null) {
            request.file(new MockMultipartFile("file", "picture.png", "image/png", file));
        }
        fields.forEach(request::param);
        return request;
    }

    static byte[] png(int width, int height) throws Exception {
        return image(width, height, "png");
    }

    static byte[] image(int width, int height, String format) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0x336699);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    ResultActions uploadAs(Role role, byte[] file, Map<String, String> fields) throws Exception {
        return asSession(upload(file, fields), token(role));
    }

    private static String sha12(byte[] bytes) throws Exception {
        return java.util.HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
                .substring(0, 12);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void anImageGoesToTheBucketAndToTheCatalog(String role) throws Exception {
        importDraft().andExpect(status().isCreated());
        byte[] file = png(800, 600);
        uploadAs(Role.valueOf(role), file, Map.of("revision", "1", "alt", "  A red cat.  "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mediaKey").value("image-a000"))
                .andExpect(jsonPath("$.data.catalog['image-a000'].kind").value("image"))
                .andExpect(jsonPath("$.data.catalog['image-a000'].source").value("remote"))
                .andExpect(jsonPath("$.data.catalog['image-a000'].alt").value("A red cat."))
                .andExpect(jsonPath("$.data.catalog['flag-brazil'].source").value("bundled"))
                .andExpect(jsonPath("$.data.unitRevision").value(2))
                .andExpect(jsonPath("$.data.problems").isEmpty());
        // O objeto é a imagem regravada: a chave leva o sha256 dela, não o do arquivo enviado.
        assertThat(this.media.objects).hasSize(1);
        String objectKey = this.media.objects.keySet().iterator().next();
        byte[] stored = this.media.objects.get(objectKey).bytes();
        assertThat(objectKey).isEqualTo("media/unit-1/image-a000-" + sha12(stored) + ".png");
        assertThat(this.media.objects.get(objectKey).contentType()).isEqualTo("image/png");
        assertThat(ImageIO.read(new ByteArrayInputStream(stored)).getWidth()).isEqualTo(800);
        String url = FakeMediaStorage.BASE + "/" + objectKey;
        // O catálogo tem a imagem; a mídia do pacote, só quando alguma Atividade a usa.
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(jsonPath("$.data.revision").value(2))
                .andExpect(jsonPath("$.data.catalog['image-a000'].url").value(url))
                .andExpect(jsonPath("$.data.media['image-a000']").doesNotExist());
    }

    @Test
    void anOptionThatUsesTheUploadedImageHasNoProblemAndTheBundleCarriesIt() throws Exception {
        importDraft().andExpect(status().isCreated());
        uploadAs(Role.CONTENT_CREATOR, png(800, 600), Map.of("revision", "1", "alt", "A cat."))
                .andExpect(status().isCreated());
        ObjectNode flags =
                (ObjectNode) validBundle().get("stages").get(1).get("activities").get(0).deepCopy();
        ((ObjectNode) flags.get("items").get(0).get("options").get(0))
                .put("mediaKey", "image-a000");
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", 1);
        body.set("activity", flags);
        send(put(DRAFT + "/activities/s2-flags"), body.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.problems").isEmpty());
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(jsonPath("$.data.media['image-a000'].source").value("remote"))
                .andExpect(jsonPath("$.data.media['image-a000'].alt").value("A cat."))
                .andExpect(jsonPath("$.data.media['flag-brazil']").doesNotExist());
    }

    @Test
    void thePrefixStartsTheMediaKeyAndAJpegIsAccepted() throws Exception {
        importDraft().andExpect(status().isCreated());
        uploadAs(
                        Role.CONTENT_CREATOR,
                        image(64, 2048, "jpg"),
                        Map.of("revision", "1", "alt", "A flag.", "prefix", "flag-chile"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mediaKey").value("flag-chile-a000"));
        FakeMediaStorage.Stored stored = this.media.objects.values().iterator().next();
        assertThat(stored.contentType()).isEqualTo("image/jpeg");
        assertThat(this.media.objects)
                .containsOnlyKeys("media/unit-1/flag-chile-a000-" + sha12(stored.bytes()) + ".jpg");
    }

    @Test
    void aWebpIsUnsupported() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, webp(), Map.of("revision", "1", "alt", "A poster.")),
                422,
                "MEDIA_TYPE_UNSUPPORTED");
        assertThat(this.media.objects).isEmpty();
    }

    /** Um WebP sem perda mínimo (cabeçalho VP8L), suficiente para a assinatura. */
    private static byte[] webp() {
        byte[] b = new byte[30];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, b, 0, 4);
        b[4] = 22;
        System.arraycopy("WEBPVP8L".getBytes(StandardCharsets.US_ASCII), 0, b, 8, 8);
        b[16] = 10;
        b[20] = 0x2F;
        return b;
    }

    @Test
    void aValidHeaderWithACorruptBodyIsUnsupported() throws Exception {
        importDraft().andExpect(status().isCreated());
        for (String format : List.of("png", "jpg")) {
            byte[] file = image(100, 100, format);
            // Mantém a assinatura e o cabeçalho com o tamanho; o resto vira lixo.
            int keep = format.equals("png") ? 33 : headerEnd(file);
            for (int i = keep; i < file.length; i++) {
                file[i] = (byte) 0x5A;
            }
            expectProblem(
                    uploadAs(Role.CONTENT_CREATOR, file, Map.of("revision", "1", "alt", "A.")),
                    422,
                    "MEDIA_TYPE_UNSUPPORTED");
        }
        assertThat(this.media.objects).isEmpty();
    }

    /** O fim do segmento SOF do JPEG: o que vem depois dele é corpo. */
    private static int headerEnd(byte[] jpeg) {
        int i = 2;
        while (true) {
            int marker = jpeg[i + 1] & 0xFF;
            int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
            i += 2 + length;
            if (marker == 0xC0) {
                return i;
            }
        }
    }

    @Test
    void aJpegWithHeightZeroIsADimensionProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        byte[] file = image(100, 100, "jpg");
        // Altura (2 bytes) logo depois do marcador, do tamanho e da precisão do SOF0.
        int at = sofStart(file) + 5;
        file[at] = 0;
        file[at + 1] = 0;
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, file, Map.of("revision", "1", "alt", "A.")),
                422,
                "MEDIA_DIMENSIONS");
        assertThat(this.media.objects).isEmpty();
    }

    private static int sofStart(byte[] jpeg) {
        int i = 2;
        while ((jpeg[i + 1] & 0xFF) != 0xC0) {
            i += 2 + (((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF));
        }
        return i;
    }

    @Test
    void theExifOfAJpegIsRemoved() throws Exception {
        importDraft().andExpect(status().isCreated());
        byte[] plain = image(100, 100, "jpg");
        byte[] exif = "Exif\0\0MM\0*\0\0\0\bGPS-SECRET".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(plain, 0, 2);
        file.write(0xFF);
        file.write(0xE1);
        file.write((exif.length + 2) >> 8);
        file.write((exif.length + 2) & 0xFF);
        file.write(exif);
        file.write(plain, 2, plain.length - 2);
        assertThat(ImageIO.read(new ByteArrayInputStream(file.toByteArray()))).isNotNull();
        uploadAs(Role.CONTENT_CREATOR, file.toByteArray(), Map.of("revision", "1", "alt", "A."))
                .andExpect(status().isCreated());
        String stored =
                new String(
                        this.media.objects.values().iterator().next().bytes(),
                        StandardCharsets.ISO_8859_1);
        assertThat(stored).doesNotContain("Exif").doesNotContain("GPS-SECRET");
    }

    @Test
    void anApngIsStoredAsASingleFrame() throws Exception {
        importDraft().andExpect(status().isCreated());
        byte[] plain = png(100, 100);
        // acTL (2 quadros) logo depois do IHDR (8 de assinatura + 25 do chunk).
        byte[] actl = {0, 0, 0, 2, 0, 0, 0, 0};
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(plain, 0, 33);
        file.write(pngChunk("acTL", actl));
        file.write(plain, 33, plain.length - 33);
        uploadAs(Role.CONTENT_CREATOR, file.toByteArray(), Map.of("revision", "1", "alt", "A."))
                .andExpect(status().isCreated());
        String stored =
                new String(
                        this.media.objects.values().iterator().next().bytes(),
                        StandardCharsets.ISO_8859_1);
        assertThat(stored).doesNotContain("acTL").doesNotContain("fcTL");
    }

    private static byte[] pngChunk(String type, byte[] data) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        crc.update(name);
        crc.update(data);
        java.nio.ByteBuffer chunk = java.nio.ByteBuffer.allocate(12 + data.length);
        chunk.putInt(data.length).put(name).put(data).putInt((int) crc.getValue());
        return chunk.array();
    }

    @Test
    void theAltCountsCodePoints() throws Exception {
        importDraft().andExpect(status().isCreated());
        // 200 emojis: 400 unidades UTF-16, 200 code points.
        String alt = "\uD83D\uDE00".repeat(ALT_MAX_FOR_TEST);
        uploadAs(Role.CONTENT_CREATOR, png(100, 100), Map.of("revision", "1", "alt", alt))
                .andExpect(status().isCreated());
        expectProblem(
                uploadAs(
                        Role.CONTENT_CREATOR,
                        png(100, 100),
                        Map.of("revision", "2", "alt", alt + "\uD83D\uDE00")),
                400,
                "VALIDATION_FAILED");
    }

    private static final int ALT_MAX_FOR_TEST = 200;

    @Test
    void anObjectStoredBeforeALostRaceIs409AndTheCatalogDoesNotChange() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.mediaUpdateMisses.set(1);
        expectProblem(
                        uploadAs(
                                Role.CONTENT_CREATOR,
                                png(800, 600),
                                Map.of("revision", "1", "alt", "A.")),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.revision").value(1));
        // O objeto já foi gravado (fica órfão no bucket); o catálogo não muda.
        assertThat(this.media.objects).hasSize(1);
        assertThat(this.store.entries.get("unit-1:unit:unit-1").media()).doesNotContain("remote");
        assertThat(revisionOf("unit-1:unit:unit-1")).isEqualTo(1);
    }

    @Test
    void anUploadWithoutTheClientHeaderIsRefused() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(
                this.mvc.perform(
                        upload(png(100, 100), Map.of("revision", "1", "alt", "A."))
                                .cookie(
                                        new Cookie(
                                                "fluveny_session", token(Role.CONTENT_CREATOR)))),
                403,
                "CLIENT_HEADER_REQUIRED");
        assertThat(this.media.objects).isEmpty();
    }

    @Test
    void aCatalogThatIsNotAnObjectCountsAsEmpty() throws Exception {
        importDraft().andExpect(status().isCreated());
        UnitDraftEntry unit = this.store.entries.get("unit-1:unit:unit-1");
        this.store.entries.put(
                "unit-1:unit:unit-1",
                new UnitDraftEntry(
                        unit.unitKey(),
                        unit.kind(),
                        unit.key(),
                        unit.json(),
                        "[]",
                        unit.revision(),
                        unit.updatedBy(),
                        unit.updatedAt()));
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.catalog").isEmpty());
        uploadAs(Role.CONTENT_CREATOR, png(100, 100), Map.of("revision", "1", "alt", "A."))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.catalog.length()").value(1));
    }

    @Test
    void theMediaKeyAvoidsTheKeysOfTheDraft() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.suffixes.script.add("a000");
        uploadAs(
                        Role.CONTENT_CREATOR,
                        png(100, 100),
                        Map.of("revision", "1", "alt", "One.", "prefix", "flag"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mediaKey").value("flag-a000"));
        // flag-a000 já está no catálogo: o próximo sufixo do roteiro vale.
        this.suffixes.script.add("a000");
        this.suffixes.script.add("b111");
        uploadAs(
                        Role.CONTENT_CREATOR,
                        png(100, 100),
                        Map.of("revision", "2", "alt", "Two.", "prefix", "flag"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.mediaKey").value("flag-b111"));
    }

    @Test
    void aGifOrATextFileIsUnsupportedAndNothingIsStored() throws Exception {
        importDraft().andExpect(status().isCreated());
        for (byte[] file :
                List.of(
                        image(100, 100, "gif"),
                        "not a picture at all, just text".getBytes(StandardCharsets.UTF_8),
                        new byte[0])) {
            expectProblem(
                    uploadAs(Role.CONTENT_CREATOR, file, Map.of("revision", "1", "alt", "A.")),
                    422,
                    "MEDIA_TYPE_UNSUPPORTED");
        }
        assertThat(this.media.objects).isEmpty();
        assertThat(revisionOf("unit-1:unit:unit-1")).isEqualTo(1);
    }

    @Test
    void anImageOverOneMebibyteIsTooLarge() throws Exception {
        importDraft().andExpect(status().isCreated());
        // Ruído não comprime: a imagem regravada passa de 1 MiB.
        BufferedImage noise = new BufferedImage(800, 800, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(42);
        for (int y = 0; y < 800; y++) {
            for (int x = 0; x < 800; x++) {
                noise.setRGB(x, y, random.nextInt());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(noise, "png", out);
        byte[] file = out.toByteArray();
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, file, Map.of("revision", "1", "alt", "A.")),
                422,
                "MEDIA_TOO_LARGE");
        assertThat(this.media.objects).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"4000x100", "100x4000", "63x100", "100x63", "2049x2048"})
    void aSideOutsideTheRangeIs422(String size) throws Exception {
        importDraft().andExpect(status().isCreated());
        String[] sides = size.split("x");
        expectProblem(
                uploadAs(
                        Role.CONTENT_CREATOR,
                        png(Integer.parseInt(sides[0]), Integer.parseInt(sides[1])),
                        Map.of("revision", "1", "alt", "A.")),
                422,
                "MEDIA_DIMENSIONS");
        assertThat(this.media.objects).isEmpty();
    }

    @Test
    void anInvalidAltOrPrefixIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        for (Map<String, String> fields :
                List.of(
                        Map.of("revision", "1"),
                        Map.of("revision", "1", "alt", "   "),
                        Map.of("revision", "1", "alt", "a".repeat(201)),
                        Map.of("revision", "1", "alt", "A.", "prefix", "Flag_Chile"),
                        Map.of("revision", "1", "alt", "A.", "prefix", "a".repeat(25)))) {
            expectProblem(
                    uploadAs(Role.CONTENT_CREATOR, png(100, 100), fields),
                    400,
                    "VALIDATION_FAILED");
        }
        assertThat(this.media.objects).isEmpty();
    }

    @Test
    void withoutABucketTheUploadIs503AndNothingChanges() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.media.enabled = false;
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, png(800, 600), Map.of("revision", "1", "alt", "A.")),
                503,
                "MEDIA_STORAGE_DISABLED");
        assertThat(this.media.objects).isEmpty();
        assertThat(revisionOf("unit-1:unit:unit-1")).isEqualTo(1);
    }

    @Test
    void aStaleRevisionIs409WithTheUnitAndTheCatalogDoesNotChange() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Hello again\",\"order\":1}")
                .andExpect(status().isOk());
        expectProblem(
                        uploadAs(
                                Role.CONTENT_CREATOR,
                                png(800, 600),
                                Map.of("revision", "1", "alt", "A.")),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.current.revision").value(2))
                .andExpect(jsonPath("$.current.unit.title").value("Hello again"));
        assertThat(this.store.entries.get("unit-1:unit:unit-1").media()).doesNotContain("remote");
    }

    @Test
    void anUploadOnAUnitWithoutDraftIs404() throws Exception {
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, png(800, 600), Map.of("revision", "1", "alt", "A.")),
                404,
                "DRAFT_NOT_FOUND");
        assertThat(this.media.objects).isEmpty();
    }

    @Test
    void anUploadWithoutFileOrRevisionIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, null, Map.of("revision", "1", "alt", "A.")),
                400,
                "VALIDATION_FAILED");
        expectProblem(
                uploadAs(Role.CONTENT_CREATOR, png(100, 100), Map.of("alt", "A.")),
                400,
                "VALIDATION_FAILED");
        assertThat(this.media.objects).isEmpty();
    }

    static List<AbstractMockHttpServletRequestBuilder<?>> allTeamRoutes() throws Exception {
        List<AbstractMockHttpServletRequestBuilder<?>> routes =
                new ArrayList<>(unitAndStageRoutes());
        routes.addAll(activityRoutes());
        routes.addAll(editorRoutes());
        routes.add(unitContentRoute());
        return routes;
    }

    /** A rota das Expressões Úteis e dos Badges da 8.7, com um corpo válido. */
    static MockHttpServletRequestBuilder unitContentRoute() throws Exception {
        return put(UNIT_CONTENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(unitContent(1, validBundle().get("unit")).toString());
    }

    /** {@code {revision, usefulExpressions, badges}} com as listas da Unidade dada. */
    static ObjectNode unitContent(long revision, JsonNode unit) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", revision);
        body.set("usefulExpressions", unit.get("usefulExpressions").deepCopy());
        body.set("badges", unit.get("badges").deepCopy());
        return body;
    }

    @Test
    void anonymousIs401OnTheDraftTeamRoutes() throws Exception {
        for (AbstractMockHttpServletRequestBuilder<?> request : allTeamRoutes()) {
            expectProblem(
                    this.mvc.perform(request.header("X-Fluveny-Client", "web")),
                    401,
                    "UNAUTHENTICATED");
        }
        assertThat(this.store.calls).hasValue(0);
    }

    @Test
    void aStudentIs403OnTheDraftTeamRoutes() throws Exception {
        String token = token(Role.STUDENT);
        for (AbstractMockHttpServletRequestBuilder<?> request : allTeamRoutes()) {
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

    // --- Atividades (história 8.3) ---

    private long revisionOf(String id) {
        return this.store.entries.get(id).revision();
    }

    private List<String> activitiesOf(String stageKey) throws Exception {
        List<String> keys = new ArrayList<>();
        MAPPER.readTree(this.store.entries.get("unit-1:stage:" + stageKey).json())
                .get("activities")
                .forEach(key -> keys.add(key.asString()));
        return keys;
    }

    private static String orderBody(long revision, List<String> keys) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", revision);
        keys.forEach(body.putArray("activities")::add);
        return body.toString();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void contentCreatorAndAdminUseTheActivityRoutes(String role) throws Exception {
        importDraft().andExpect(status().isCreated());
        String token = token(Role.valueOf(role));
        asSession(activityRoutes().get(0), token).andExpect(status().isCreated());
        List<String> reversed = new ArrayList<>(activitiesOf("s1-meet-alex")).reversed();
        asSession(
                        put(STAGE + "/activity-order")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        orderBody(
                                                revisionOf("unit-1:stage:s1-meet-alex"), reversed)),
                        token)
                .andExpect(status().isOk());
        asSession(activityRoutes().get(2), token).andExpect(status().isOk());
    }

    @Test
    void aNewChoiceGoesToTheEndEmptyAndPointsItsRequiredFields() throws Exception {
        importDraft().andExpect(status().isCreated());
        String body =
                send(post(STAGE + "/activities"), "{\"type\":\"choice\"}")
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.data.activity.activityKey").value("choice-a000"))
                        .andExpect(jsonPath("$.data.activity.type").value("choice"))
                        .andExpect(jsonPath("$.data.activity.revision").value(1))
                        .andExpect(jsonPath("$.data.activity.activity.type").value("choice"))
                        .andExpect(
                                jsonPath("$.data.activity.activity.activityKey")
                                        .value("choice-a000"))
                        .andExpect(jsonPath("$.data.activity.activity.length()").value(2))
                        .andExpect(jsonPath("$.data.stageRevision").value(2))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        List<String> pointers = new ArrayList<>();
        MAPPER.readTree(body)
                .at("/data/problems")
                .forEach(problem -> {
                    if ("units/unit-1/stages/s1-meet-alex.json"
                            .equals(problem.get("file").asString())) {
                        pointers.add(problem.get("pointer").asString());
                    }
                });
        assertThat(pointers).isNotEmpty().allMatch(p -> p.startsWith("/activities/10"));
        // Os campos obrigatórios da Escolha (title, items, xp) aparecem como pendência.
        List<String> required = new ArrayList<>();
        MAPPER.readTree(body)
                .at("/data/problems")
                .forEach(problem -> {
                    if ("SCHEMA_VIOLATION".equals(problem.get("rule").asString())
                            && "choice-a000".equals(problem.get("key").asString())) {
                        required.add(problem.get("pointer").asString());
                    }
                });
        assertThat(required)
                .contains("/activities/10/title", "/activities/10/items", "/activities/10/xp");
        assertThat(activitiesOf("s1-meet-alex")).hasSize(11).last().isEqualTo("choice-a000");
        asSession(get(DRAFT), token(Role.CONTENT_CREATOR))
                .andExpect(
                        jsonPath("$.data.stages[0].activities[10].activityKey")
                                .value("choice-a000"))
                .andExpect(jsonPath("$.data.stages[0].revision").value(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"choice:truefalse", "venn", "swipe", "nao-existe", "CHOICE"})
    void aTypeThatThePublicationRefusesIs422(String type) throws Exception {
        importDraft().andExpect(status().isCreated());
        int before = this.store.entries.size();
        expectProblem(
                        send(post(STAGE + "/activities"), "{\"type\":\"" + type + "\"}"),
                        422,
                        "UNSUPPORTED_ACTIVITY_TYPE")
                .andExpect(jsonPath("$.detail").value(not(containsString(type))));
        assertThat(this.store.entries).hasSize(before);
        assertThat(revisionOf("unit-1:stage:s1-meet-alex")).isEqualTo(1);
    }

    @Test
    void creatingWithoutTypeIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(send(post(STAGE + "/activities"), "{}"), 400, "VALIDATION_FAILED");
        expectProblem(
                send(post(STAGE + "/activities"), "{\"type\":\" \"}"), 400, "VALIDATION_FAILED");
    }

    @Test
    void anActivityOnAMissingStageOrUnitIs404() throws Exception {
        expectProblem(
                send(post(STAGE + "/activities"), "{\"type\":\"choice\"}"), 404, "DRAFT_NOT_FOUND");
        importDraft().andExpect(status().isCreated());
        expectProblem(
                send(post(DRAFT + "/stages/nao-existe/activities"), "{\"type\":\"choice\"}"),
                404,
                "STAGE_NOT_FOUND");
    }

    @Test
    void anActivityKeyUsedByTheDraftOrByAVersionNeverComesBack() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode published = validBundle();
        ((ObjectNode) published.get("stages").get(1).get("activities").get(0))
                .put("activityKey", "gaps-bbbb");
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "4".repeat(64),
                        "unit-1",
                        1,
                        1,
                        published.toString(),
                        Instant.now()));
        // aaaa: chave de um Estágio do rascunho; bbbb: chave de Atividade de uma versão.
        this.store.entries.put(
                "unit-1:stage:gaps-aaaa",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.STAGE,
                        "gaps-aaaa",
                        "{}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        // dddd: chave de outra Atividade do rascunho.
        this.store.entries.put(
                "unit-1:activity:gaps-dddd",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.ACTIVITY,
                        "gaps-dddd",
                        "{}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "dddd", "cccc"));
        send(post(STAGE + "/activities"), "{\"type\":\"gaps\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.activity.activityKey").value("gaps-cccc"));
    }

    @Test
    void reorderingActivitiesNeedsAnExactPermutation() throws Exception {
        importDraft().andExpect(status().isCreated());
        List<String> keys = activitiesOf("s1-meet-alex");
        List<String> missing = keys.subList(1, keys.size());
        List<String> repeated = new ArrayList<>(missing);
        repeated.add(keys.get(1));
        List<String> foreign = new ArrayList<>(missing);
        foreign.add("s2-flags");
        for (List<String> wrong : List.of(missing, repeated, foreign, List.<String>of())) {
            expectProblem(
                    send(put(STAGE + "/activity-order"), orderBody(1, wrong)),
                    422,
                    "ACTIVITY_ORDER_MISMATCH");
        }
        List<String> reversed = new ArrayList<>(keys).reversed();
        send(put(STAGE + "/activity-order"), orderBody(1, reversed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage.revision").value(2))
                .andExpect(jsonPath("$.data.stage.stage.activities[0]").value(reversed.get(0)))
                .andExpect(
                        jsonPath("$.data.stage.activities[0].activityKey").value(reversed.get(0)))
                .andExpect(jsonPath("$.data.unitRevision").value(1));
        assertThat(activitiesOf("s1-meet-alex")).isEqualTo(reversed);
        expectProblem(
                        send(put(STAGE + "/activity-order"), orderBody(1, keys)),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.current.revision").value(2));
        expectProblem(
                send(put(DRAFT + "/stages/nao-existe/activity-order"), orderBody(1, keys)),
                404,
                "STAGE_NOT_FOUND");
        expectProblem(
                send(put(STAGE + "/activity-order"), "{\"revision\":2}"), 400, "VALIDATION_FAILED");
    }

    @Test
    void creatingRetriesWithAFreshKeyWhenTheStageChanged() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.insertActivityMisses.set(1);
        int before = this.store.entries.size();
        send(post(STAGE + "/activities"), "{\"type\":\"choice\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.activity.activityKey").value("choice-a001"))
                .andExpect(jsonPath("$.data.stageRevision").value(2));
        assertThat(this.store.entries).hasSize(before + 1);
        assertThat(activitiesOf("s1-meet-alex")).hasSize(11).last().isEqualTo("choice-a001");
    }

    @Test
    void creatingIs409WhenTheStageKeepsChanging() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.insertActivityMisses.set(100);
        int before = this.store.entries.size();
        expectProblem(
                        send(post(STAGE + "/activities"), "{\"type\":\"choice\"}"),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current").doesNotExist());
        assertThat(this.store.entries).hasSize(before);
        assertThat(revisionOf("unit-1:stage:s1-meet-alex")).isEqualTo(1);
    }

    @Test
    void removingRetriesWhenTheStageChangedAndKeepsTheOtherChange() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.stageChangesOnRemove.set(1);
        asSession(
                        delete(STAGE + "/activities/s1-greetings").param("revision", "1"),
                        token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stageRevision").value(3));
        assertThat(this.store.entries).doesNotContainKey("unit-1:activity:s1-greetings");
        assertThat(activitiesOf("s1-meet-alex"))
                .hasSize(10)
                .contains("other-1")
                .doesNotContain("s1-greetings");
    }

    @Test
    void removingIs409WhenTheStageKeepsChanging() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.store.stageChangesOnRemove.set(100);
        expectProblem(
                        asSession(
                                delete(STAGE + "/activities/s1-greetings").param("revision", "1"),
                                token(Role.CONTENT_CREATOR)),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current").doesNotExist());
        assertThat(this.store.entries).containsKey("unit-1:activity:s1-greetings");
        assertThat(activitiesOf("s1-meet-alex")).contains("s1-greetings");
    }

    @Test
    void removingAnActivityTakesTheDocumentAndTheKey() throws Exception {
        importDraft().andExpect(status().isCreated());
        String token = token(Role.CONTENT_CREATOR);
        int before = this.store.entries.size();
        expectProblem(
                        asSession(
                                delete(STAGE + "/activities/s1-greetings").param("revision", "2"),
                                token),
                        409,
                        "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.activityKey").value("s1-greetings"))
                .andExpect(jsonPath("$.current.revision").value(1));
        assertThat(this.store.entries).hasSize(before);
        expectProblem(
                asSession(delete(STAGE + "/activities/s2-flags").param("revision", "1"), token),
                404,
                "ACTIVITY_NOT_FOUND");
        expectProblem(
                asSession(delete(STAGE + "/activities/s1-greetings"), token),
                400,
                "VALIDATION_FAILED");

        asSession(delete(STAGE + "/activities/s1-greetings").param("revision", "1"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stageRevision").value(2))
                .andExpect(jsonPath("$.data.problems").isArray());
        assertThat(this.store.entries).hasSize(before - 1);
        assertThat(this.store.entries).doesNotContainKey("unit-1:activity:s1-greetings");
        assertThat(activitiesOf("s1-meet-alex")).hasSize(9).doesNotContain("s1-greetings");
        expectProblem(
                asSession(delete(STAGE + "/activities/s1-greetings").param("revision", "1"), token),
                404,
                "ACTIVITY_NOT_FOUND");
        expectProblem(
                asSession(
                        delete(DRAFT + "/stages/nao-existe/activities/s1-greetings")
                                .param("revision", "1"),
                        token),
                404,
                "STAGE_NOT_FOUND");
    }

    // --- Apoio ao formulário de Atividade (história 8.4) ---

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void theSchemaComesWithTheEditorAnnotations(String role) throws Exception {
        String choice = "$.data.files['activities/choice.schema.json']";
        asSession(get(SCHEMA), token(Role.valueOf(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.editorTypes.length()").value(14))
                .andExpect(jsonPath("$.data.editorTypes[0]").value("dialogue"))
                .andExpect(jsonPath("$.data.editorTypes[8]").value("speech"))
                .andExpect(jsonPath("$.data.editorTypes[13]").value("venn"))
                .andExpect(
                        jsonPath(
                                        choice
                                                + ".$defs.item.properties.correctOptionKey"
                                                + "['x-fluveny-editor'].widget")
                                .value("keyRef"))
                .andExpect(
                        jsonPath(
                                        choice
                                                + ".$defs.item.properties.correctOptionKey"
                                                + "['x-fluveny-editor'].refersTo")
                                .value("options"))
                .andExpect(
                        jsonPath(
                                        choice
                                                + ".$defs.item.properties.justification"
                                                + "['x-fluveny-editor'].label")
                                .value("Justificativa"))
                .andExpect(
                        jsonPath(
                                        choice
                                                + ".$defs.item.properties.justification"
                                                + "['x-fluveny-editor'].help")
                                .isString())
                .andExpect(
                        jsonPath("$.data.files['text.schema.json']['x-fluveny-editor'].widget")
                                .value("contentText"))
                .andExpect(jsonPath("$.data.files['key.schema.json']").exists())
                .andExpect(jsonPath("$.data.files['media.schema.json']").exists())
                .andExpect(jsonPath("$.data.files['unit.schema.json']").exists())
                .andExpect(jsonPath("$.data.files['stage.schema.json']").exists())
                .andExpect(jsonPath("$.data.files['activities/venn.schema.json']").exists())
                .andExpect(jsonPath("$.data.widgets.length()").value(16))
                .andExpect(jsonPath("$.data.widgets").value(hasItems("ruleByType", "stageRef")))
                .andExpect(
                        jsonPath("$.data.unitEditor")
                                .value(contains("usefulExpressions", "badges")))
                .andExpect(
                        jsonPath(
                                        "$.data.files['unit.schema.json'].$defs.badge.properties"
                                                + ".rule['x-fluveny-editor'].widget")
                                .value("ruleByType"))
                .andExpect(
                        jsonPath(
                                        "$.data.files['unit.schema.json'].$defs.badge.properties"
                                                + ".rule['x-fluveny-editor'].typeLabels"
                                                + ".STAGE_COMPLETED")
                                .value("Concluir um Estágio"))
                .andExpect(
                        jsonPath(
                                        "$.data.files['unit.schema.json'].$defs.stageCompletedRule"
                                                + ".properties.stageKey['x-fluveny-editor'].widget")
                                .value("stageRef"))
                .andExpect(jsonPath("$.data.widgets[0]").value("contentText"))
                .andExpect(
                        jsonPath("$.data.widgets")
                                .value(
                                        hasItems(
                                                "variableName",
                                                "swipeItemRef",
                                                "emoji",
                                                "exclusiveGroup")))
                .andExpect(
                        jsonPath(
                                        "$.data.files['activities/reading.schema.json']"
                                                + "['x-fluveny-editor'].exclusive[0]")
                                .value(contains("paragraphs", "posters", "entries")))
                .andExpect(
                        jsonPath(
                                        "$.data.files['activities/reading.schema.json']"
                                                + ".properties.signature"
                                                + "['x-fluveny-editor'].visibleWhen.present")
                                .value(true))
                .andExpect(
                        jsonPath(
                                        "$.data.files['activities/venn.schema.json']"
                                                + ".$defs.item.properties.swipeItemKey"
                                                + "['x-fluveny-editor'].widget")
                                .value("swipeItemRef"));
        assertThat(this.store.calls).hasValue(0);
    }

    @Test
    void aNewKeyHasThePrefixAndASuffix() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(post(DRAFT + "/keys"), "{\"prefix\":\"item\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("item-a000"));
    }

    @Test
    void aNewKeyAvoidsTheItemKeysOfTheDraftAndOfTheVersions() throws Exception {
        importDraft().andExpect(status().isCreated());
        // aaaa: chave de opção dentro de uma Atividade do rascunho.
        this.store.entries.put(
                "unit-1:activity:choice-zzzz",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.ACTIVITY,
                        "choice-zzzz",
                        "{\"type\":\"choice\",\"activityKey\":\"choice-zzzz\",\"items\":[{"
                                + "\"itemKey\":\"opt-eeee\",\"correctOptionKey\":\"opt-ffff\","
                                + "\"options\":[{\"optionKey\":\"opt-aaaa\"}]}]}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        // bbbb: chave de item dentro de uma Atividade de uma versão.
        ObjectNode published = validBundle();
        ObjectNode activity = (ObjectNode) published.get("stages").get(0).get("activities").get(0);
        ArrayNode lines = activity.putArray("extra");
        lines.addObject().put("itemKey", "opt-bbbb");
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "5".repeat(64),
                        "unit-1",
                        1,
                        1,
                        published.toString(),
                        Instant.now()));
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "eeee", "ffff", "cccc"));
        send(post(DRAFT + "/keys"), "{\"prefix\":\"opt\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("opt-cccc"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"prefix\":\"\"}",
                "{\"prefix\":\"Item\"}",
                "{\"prefix\":\"item_key\"}",
                "{\"prefix\":\"-item\"}",
                "{\"prefix\":\"abcdefghij-abcdefghij-abc\"}"
            })
    void anInvalidPrefixIs400(String body) throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(send(post(DRAFT + "/keys"), body), 400, "VALIDATION_FAILED");
    }

    @Test
    void aPrefixOf24CharactersIsAccepted() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(post(DRAFT + "/keys"), "{\"prefix\":\"abcdefghij-abcdefghij-ab\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("abcdefghij-abcdefghij-ab-a000"));
    }

    /** Pede uma chave com o prefixo, depois de pôr os sufixos no roteiro. */
    ResultActions newKey(String prefix, String... suffixes) throws Exception {
        this.suffixes.script.addAll(List.of(suffixes));
        return send(post(DRAFT + "/keys"), "{\"prefix\":\"" + prefix + "\"}");
    }

    @Test
    void aNewKeyAvoidsTheExpressionAndStageKeysOfTheDraft() throws Exception {
        importDraft().andExpect(status().isCreated());
        // nice-to-meet-you: expressionKey de unit.usefulExpressions.
        newKey("nice-to-meet", "you", "zzzz")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("nice-to-meet-zzzz"));
        // s1-meet-alex: chave de Estágio.
        newKey("s1-meet", "alex", "zzzz")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("s1-meet-zzzz"));
    }

    @Test
    void aNewKeyAvoidsTheMediaCatalogAndTheTextMarkup() throws Exception {
        importDraft().andExpect(status().isCreated());
        UnitDraftEntry unit = this.store.entries.get("unit-1:unit:unit-1");
        ObjectNode media = (ObjectNode) MAPPER.readTree(unit.media());
        media.putObject("orphan-pic").put("kind", "image");
        this.store.entries.put(
                unit.id(),
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.UNIT,
                        "unit-1",
                        unit.json(),
                        media.toString(),
                        unit.revision(),
                        unit.updatedBy(),
                        unit.updatedAt()));
        this.store.entries.put(
                "unit-1:activity:expression-zzzz",
                new UnitDraftEntry(
                        "unit-1",
                        DraftKind.ACTIVITY,
                        "expression-zzzz",
                        "{\"sentence\":\"Say [[hi there|hi-mark]] now.\"}",
                        null,
                        1,
                        "import",
                        Instant.now()));
        newKey("orphan", "pic", "zzzz")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("orphan-zzzz"));
        newKey("hi", "mark", "zzzz")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("hi-zzzz"));
    }

    @Test
    void severalKeysAreDistinctAndAvoidTheUnsavedOnes() throws Exception {
        importDraft().andExpect(status().isCreated());
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "aaaa", "cccc", "dddd"));
        send(post(DRAFT + "/keys"), "{\"prefix\":\"opt\",\"count\":3,\"avoid\":[\"opt-bbbb\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("opt-aaaa"))
                .andExpect(jsonPath("$.data.keys.length()").value(3))
                .andExpect(jsonPath("$.data.keys[0]").value("opt-aaaa"))
                .andExpect(jsonPath("$.data.keys[1]").value("opt-cccc"))
                .andExpect(jsonPath("$.data.keys[2]").value("opt-dddd"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"prefix\":\"opt\",\"count\":0}",
                "{\"prefix\":\"opt\",\"count\":11}",
                "{\"prefix\":\"opt\",\"avoid\":[null]}"
            })
    void anInvalidCountOrAvoidIs400(String body) throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(send(post(DRAFT + "/keys"), body), 400, "VALIDATION_FAILED");
    }

    @Test
    void tooManyKeysToAvoidIs400() throws Exception {
        importDraft().andExpect(status().isCreated());
        ArrayNode avoid = MAPPER.createArrayNode();
        for (int i = 0; i < 201; i++) {
            avoid.add("opt-" + i);
        }
        ObjectNode body = MAPPER.createObjectNode();
        body.put("prefix", "opt");
        body.set("avoid", avoid);
        expectProblem(send(post(DRAFT + "/keys"), body.toString()), 400, "VALIDATION_FAILED");
    }

    @Test
    void aMalformedUnitKeyOnKeysIs400() throws Exception {
        expectProblem(
                send(post(LIST + "/Unit_1/keys"), "{\"prefix\":\"item\"}"), 400, "INVALID_ID");
    }

    @Test
    void noFreeSuffixForAKeyIs500() throws Exception {
        importDraft().andExpect(status().isCreated());
        String[] taken = new String[20];
        java.util.Arrays.fill(taken, "alex");
        expectProblem(newKey("s1-meet", taken), 500, "INTERNAL_ERROR");
    }

    @Test
    void aNewKeyOnAUnitWithoutDraftIs404() throws Exception {
        expectProblem(send(post(DRAFT + "/keys"), "{\"prefix\":\"item\"}"), 404, "DRAFT_NOT_FOUND");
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

    /**
     * O rascunho com o Swipe de {@link SwipeFixtures#ITEMS} no fim do Estágio 1 e o Venn {@code
     * s3-compare} (coffee, tea, cake e sandwich) no fim do Estágio 2: sem pendência.
     */
    private ObjectNode importDraftWithSwipeAndVenn() throws Exception {
        ObjectNode bundle = validBundle();
        SwipeFixtures.addSwipe(bundle);
        try (InputStream in =
                DraftRoutesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/venn-activity-full.json")) {
            ((ArrayNode) bundle.get("stages").get(1).get("activities")).add(MAPPER.readTree(in));
        }
        importBundle("unit-1", bundle).andExpect(status().isCreated());
        return bundle;
    }

    /** Grava a Atividade (revisão 1) e devolve a resposta. */
    private ResultActions saveActivity(JsonNode activity) throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("revision", 1);
        body.set("activity", activity);
        return asSession(
                        put(DRAFT + "/activities/" + activity.get("activityKey").asString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body.toString()),
                        token(Role.CONTENT_CREATOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activity.revision").value(2));
    }

    private static final String S1_FILE = "units/unit-1/stages/s1-meet-alex.json";

    private static final String S2_FILE = "units/unit-1/stages/s2-where-from.json";

    /** A pendência {@code UNKNOWN_SWIPE_ITEM} no arquivo e no ponteiro. */
    private static String unknownSwipeItem(String file, String pointer) {
        return "$.data.problems[?(@.rule == 'UNKNOWN_SWIPE_ITEM' && @.file == '"
                + file
                + "' && @.pointer == '"
                + pointer
                + "')]";
    }

    private static ObjectNode choiceWithWhenLikes(ObjectNode bundle, String whenLikes) {
        ObjectNode choice =
                (ObjectNode) bundle.get("stages").get(1).get("activities").get(0).deepCopy();
        assertThat(choice.get("activityKey").asString()).isEqualTo("s2-flags");
        ((ObjectNode) choice.get("items").get(0))
                .putArray("personalized")
                .addObject()
                .put("whenLikes", whenLikes)
                .put("correctOptionKey", "japan");
        return choice;
    }

    /**
     * Gosto que não existe (história 8.5): um {@code whenLikes} sem Swipe da Unidade com esse item
     * é gravado, e volta como pendência {@code UNKNOWN_SWIPE_ITEM} no ponteiro, não como erro.
     */
    @Test
    void aChoiceWhenLikesOutsideTheUnitSwipesIsAProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        saveActivity(choiceWithWhenLikes(validBundle(), "tea"))
                .andExpect(
                        jsonPath(
                                        unknownSwipeItem(
                                                S2_FILE,
                                                "/activities/0/items/0/personalized/0/whenLikes"))
                                .isNotEmpty());
    }

    @Test
    void aWhenLikesOfAUnitSwipeItemIsNoProblem() throws Exception {
        ObjectNode bundle = importDraftWithSwipeAndVenn();
        saveActivity(choiceWithWhenLikes(bundle, "tea"))
                .andExpect(jsonPath("$.data.problems").isEmpty());
    }

    @Test
    void aSpeechWhenLikesOutsideTheUnitSwipesIsAProblem() throws Exception {
        ObjectNode bundle = importDraftWithSwipeAndVenn();
        ObjectNode speech =
                (ObjectNode) bundle.get("stages").get(0).get("activities").get(4).deepCopy();
        assertThat(speech.get("type").asString()).isEqualTo("speech");
        speech.putArray("personalized")
                .addObject()
                .put("whenLikes", "milk")
                .put("target", "Milk, please.");
        saveActivity(speech)
                .andExpect(
                        jsonPath(
                                        unknownSwipeItem(
                                                S1_FILE, "/activities/4/personalized/0/whenLikes"))
                                .isNotEmpty());
    }

    @Test
    void aVennSwipeItemKeyOutsideTheUnitSwipesIsAProblem() throws Exception {
        ObjectNode bundle = importDraftWithSwipeAndVenn();
        ObjectNode venn =
                (ObjectNode) bundle.get("stages").get(1).get("activities").get(1).deepCopy();
        assertThat(venn.get("type").asString()).isEqualTo("venn");
        ((ObjectNode) venn.get("items").get(0)).put("swipeItemKey", "milk");
        saveActivity(venn)
                .andExpect(
                        jsonPath(unknownSwipeItem(S2_FILE, "/activities/1/items/0/swipeItemKey"))
                                .isNotEmpty());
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

    // --- Expressões Úteis e Badges (história 8.7) ---

    private ResultActions saveUnitContent(ObjectNode body) throws Exception {
        return send(put(UNIT_CONTENT), body.toString());
    }

    private static String problem(String rule, String pointer) {
        return "$.data.problems[?(@.rule == '" + rule + "' && @.pointer == '" + pointer + "')]";
    }

    /** Uma Unidade com um Badge a mais, de {@code STAGE_COMPLETED} no Estágio dado. */
    private static ObjectNode withStageBadge(ObjectNode body, String stageKey) {
        ((ArrayNode) body.get("badges"))
                .addObject()
                .put("badgeKey", "stage-one")
                .put("name", "Stage 1")
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", "Finish stage 1.")
                .putObject("rule")
                .put("type", "STAGE_COMPLETED")
                .put("stageKey", stageKey);
        return body;
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void savingTheUnitContentKeepsTheRestOfTheUnit(String role) throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = withStageBadge(unitContent(1, validBundle().get("unit")), "s1-meet-alex");
        ((ArrayNode) body.get("usefulExpressions"))
                .addObject()
                .put("expressionKey", "see-you")
                .put("term", "See you")
                .put("meaning", "Até mais")
                .putArray("examples")
                .add("See you tomorrow!");
        asSession(
                        put(UNIT_CONTENT)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body.toString()),
                        token(Role.valueOf(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.unit.revision").value(2))
                .andExpect(jsonPath("$.data.unit.unit.title").value("Unit 1: Hello!"))
                .andExpect(jsonPath("$.data.unit.unit.order").value(1))
                .andExpect(jsonPath("$.data.unit.unit.schemaVersion").value(1))
                .andExpect(
                        jsonPath("$.data.unit.unit.stages")
                                .value(contains("s1-meet-alex", "s2-where-from")))
                .andExpect(jsonPath("$.data.unit.unit.usefulExpressions.length()").value(3))
                .andExpect(
                        jsonPath("$.data.unit.unit.usefulExpressions[2].expressionKey")
                                .value("see-you"))
                .andExpect(jsonPath("$.data.unit.unit.badges.length()").value(2))
                .andExpect(
                        jsonPath("$.data.unit.unit.badges[1].rule.stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.data.problems").isEmpty());
        // A mídia do catálogo fica, e o rascunho remontado traz a Unidade nova.
        assertThat(this.store.entries.get("unit-1:unit:unit-1").media())
                .contains("badge-campus-explorer");
        send(get(DRAFT), "")
                .andExpect(jsonPath("$.data.revision").value(2))
                .andExpect(jsonPath("$.data.unit.badges.length()").value(2));
    }

    @Test
    void aStaleRevisionOnTheUnitContentIs409WithTheUnit() throws Exception {
        importDraft().andExpect(status().isCreated());
        send(put(DRAFT + "/unit"), "{\"revision\":1,\"title\":\"Hello again\",\"order\":1}")
                .andExpect(status().isOk());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ArrayNode) body.get("usefulExpressions")).removeAll();
        expectProblem(saveUnitContent(body), 409, "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.current.revision").value(2))
                .andExpect(jsonPath("$.current.unit.title").value("Hello again"))
                .andExpect(jsonPath("$.current.unit.usefulExpressions.length()").value(2));
        // Nada mudou no rascunho.
        send(get(DRAFT), "")
                .andExpect(jsonPath("$.data.revision").value(2))
                .andExpect(jsonPath("$.data.unit.usefulExpressions.length()").value(2))
                .andExpect(jsonPath("$.data.unit.badges.length()").value(1));
    }

    @Test
    void emptyListsEmptyTheExpressionsAndTheBadges() throws Exception {
        importDraft().andExpect(status().isCreated());
        saveUnitContent(
                        (ObjectNode)
                                MAPPER.readTree(
                                        "{\"revision\":1,\"usefulExpressions\":[],\"badges\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.unit.usefulExpressions").isEmpty())
                .andExpect(jsonPath("$.data.unit.unit.badges").isEmpty());
        send(get(DRAFT), "")
                .andExpect(jsonPath("$.data.unit.usefulExpressions").isEmpty())
                .andExpect(jsonPath("$.data.unit.badges").isEmpty());
    }

    @Test
    void savingTheUnitContentRecordsTheAuthorAndTheTime() throws Exception {
        importDraft().andExpect(status().isCreated());
        UnitDraftEntry before = this.store.entries.get("unit-1:unit:unit-1");
        assertThat(before.updatedBy()).isEqualTo(UnitDraftEntry.IMPORT);
        saveUnitContent(unitContent(1, validBundle().get("unit"))).andExpect(status().isOk());
        UnitDraftEntry after = this.store.entries.get("unit-1:unit:unit-1");
        assertThat(after.updatedBy()).isNotEqualTo(UnitDraftEntry.IMPORT).isNotBlank();
        assertThat(after.updatedAt()).isAfterOrEqualTo(before.updatedAt());
        send(get(DRAFT), "")
                .andExpect(jsonPath("$.data.updatedBy").value(after.updatedBy()))
                .andExpect(jsonPath("$.data.updatedAt").value(after.updatedAt().toString()));
    }

    @Test
    void aNullItemIsASchemaProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ArrayNode) body.get("badges")).addNull();
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.unit.badges[1]").value(nullValue()))
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'SCHEMA_VIOLATION' && @.file"
                                                + " == '"
                                                + UNIT_FILE
                                                + "' && @.pointer =~ /\\/badges\\/1(\\/.*)?/)]")
                                .isNotEmpty());
    }

    @Test
    void aRepeatedBadgeKeyOrExpressionKeyIsADuplicateKey() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ArrayNode badges = (ArrayNode) body.get("badges");
        badges.add(badges.get(0).deepCopy());
        ((ObjectNode) badges.get(1)).putObject("rule").put("type", "EXTRA_HELP_COUNT").put("n", 1);
        ArrayNode expressions = (ArrayNode) body.get("usefulExpressions");
        expressions.add(expressions.get(0).deepCopy());
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'DUPLICATE_KEY' && @.key =="
                                                + " 'campus-explorer')]")
                                .isNotEmpty())
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'DUPLICATE_KEY' && @.key =="
                                                + " 'nice-to-meet-you')]")
                                .isNotEmpty());
    }

    @Test
    void aBadgeArtOutsideTheCatalogIsMediaNotFound() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ObjectNode) body.get("badges").get(0)).put("mediaKey", "badge-nowhere");
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath(problem("MEDIA_NOT_FOUND", "/badges/0/mediaKey")).isNotEmpty());
    }

    /** Um rascunho de outra Unidade com um Badge {@code badgeKey}. */
    private void otherUnitDraftWithBadge(String unitKey, String badgeKey) {
        UnitDraftEntry entry =
                new UnitDraftEntry(
                        unitKey,
                        DraftKind.UNIT,
                        unitKey,
                        "{\"unitKey\":\""
                                + unitKey
                                + "\",\"order\":2,\"badges\":[{\"badgeKey\":\""
                                + badgeKey
                                + "\"}]}",
                        "{}",
                        1,
                        UnitDraftEntry.IMPORT,
                        Instant.now());
        this.store.entries.put(entry.id(), entry);
    }

    /** Uma versão publicada de outra Unidade com um Badge {@code badgeKey}. */
    private void otherUnitVersionWithBadge(String unitKey, String badgeKey) {
        ObjectNode bundle = MAPPER.createObjectNode();
        bundle.putObject("unit")
                .put("unitKey", unitKey)
                .putArray("badges")
                .addObject()
                .put("badgeKey", badgeKey);
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "7".repeat(64),
                        unitKey,
                        1,
                        3,
                        bundle.toString(),
                        Instant.now()));
    }

    /**
     * {@code badgeKey} é único entre as Unidades ({@code userId_badgeKey} em {@code learning}): um
     * Badge cuja chave já existe no rascunho ou numa versão de outra Unidade é {@code
     * DUPLICATE_KEY} no ponteiro {@code /badges/i/badgeKey}.
     */
    @Test
    void aBadgeKeyOfAnotherUnitIsADuplicateKey() throws Exception {
        importDraft().andExpect(status().isCreated());
        otherUnitDraftWithBadge("unit-2", "stage-one");
        otherUnitVersionWithBadge("unit-3", "campus-explorer");
        saveUnitContent(withStageBadge(unitContent(1, validBundle().get("unit")), "s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(problem("DUPLICATE_KEY", "/badges/0/badgeKey")).isNotEmpty())
                .andExpect(jsonPath(problem("DUPLICATE_KEY", "/badges/1/badgeKey")).isNotEmpty());
        // O mesmo badgeKey numa versão da própria Unidade não é repetição.
        this.versions.versions.clear();
        this.versions.insertIfAbsent(
                new UnitVersion(
                        "sha256:" + "8".repeat(64),
                        "unit-1",
                        1,
                        1,
                        validBundle().toString(),
                        Instant.now()));
        send(get(DRAFT), "")
                .andExpect(jsonPath(problem("DUPLICATE_KEY", "/badges/0/badgeKey")).isEmpty());
    }

    @Test
    void aNewKeyAvoidsTheBadgeKeysOfOtherUnits() throws Exception {
        importDraft().andExpect(status().isCreated());
        otherUnitDraftWithBadge("unit-2", "badge-aaaa");
        otherUnitVersionWithBadge("unit-3", "badge-bbbb");
        this.suffixes.script.addAll(List.of("aaaa", "bbbb", "cccc"));
        send(post(DRAFT + "/keys"), "{\"prefix\":\"badge\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.key").value("badge-cccc"));
    }

    @Test
    void aRuleOnAStageOutsideTheUnitIsAProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        saveUnitContent(withStageBadge(unitContent(1, validBundle().get("unit")), "s9-nowhere"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.revision").value(2))
                .andExpect(
                        jsonPath(problem("BADGE_STAGE_NOT_FOUND", "/badges/1/rule/stageKey"))
                                .isNotEmpty());
    }

    @Test
    void twoUnitCompletedBadgesAreAProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ArrayNode) body.get("badges"))
                .addObject()
                .put("badgeKey", "unit-done")
                .put("name", "Unit Done")
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", "Finish the unit again.")
                .putObject("rule")
                .put("type", "UNIT_COMPLETED");
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath(problem("DUPLICATE_BADGE_RULE", "/badges/0/rule")).isNotEmpty())
                .andExpect(
                        jsonPath(problem("DUPLICATE_BADGE_RULE", "/badges/1/rule")).isNotEmpty());
    }

    /**
     * Expressão que sai mas ainda é usada: o {@code [[texto|expressionKey]]} das Atividades vira
     * pendência {@code INVALID_MARKUP} no texto da Atividade (a regra que já existia).
     */
    @Test
    void removingAnExpressionInUseIsAProblemInTheActivityText() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ArrayNode) body.get("usefulExpressions")).remove(1);
        assertThat(validBundle().at("/unit/usefulExpressions/1/expressionKey").asString())
                .isEqualTo("be-from");
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'INVALID_MARKUP' && @.file =="
                                                + " '"
                                                + S2_FILE
                                                + "' && @.pointer =="
                                                + " '/activities/0/items/0/justification')]")
                                .isNotEmpty());
    }

    @Test
    void aBadgeOutsideTheSchemaIsSavedAsAProblem() throws Exception {
        importDraft().andExpect(status().isCreated());
        ObjectNode body = unitContent(1, validBundle().get("unit"));
        ((ArrayNode) body.get("badges"))
                .addObject()
                .put("badgeKey", "mystery")
                .put("name", "Mystery")
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", "Who knows.")
                .putObject("rule")
                .put("type", "LOGGED_IN_TODAY");
        ((ArrayNode) body.get("usefulExpressions")).add("not an expression");
        saveUnitContent(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit.revision").value(2))
                .andExpect(
                        jsonPath("$.data.unit.unit.badges[1].rule.type").value("LOGGED_IN_TODAY"))
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'SCHEMA_VIOLATION' && @.file"
                                                + " == '"
                                                + UNIT_FILE
                                                + "' && @.pointer =~ /\\/badges\\/1(\\/.*)?/)]")
                                .isNotEmpty())
                .andExpect(
                        jsonPath(
                                        "$.data.problems[?(@.rule == 'SCHEMA_VIOLATION' && @.file"
                                                + " == '"
                                                + UNIT_FILE
                                                + "' && @.pointer =~"
                                                + " /\\/usefulExpressions\\/2(\\/.*)?/)]")
                                .isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"revision\":1,\"usefulExpressions\":{},\"badges\":[]}",
                "{\"revision\":1,\"usefulExpressions\":\"x\",\"badges\":[]}",
                "{\"revision\":1,\"usefulExpressions\":null,\"badges\":[]}",
                "{\"revision\":1,\"badges\":[]}",
                "{\"revision\":1,\"usefulExpressions\":[],\"badges\":{}}",
                "{\"revision\":1,\"usefulExpressions\":[],\"badges\":3}",
                "{\"revision\":1,\"usefulExpressions\":[],\"badges\":null}",
                "{\"revision\":1,\"usefulExpressions\":[]}",
                "{\"usefulExpressions\":[],\"badges\":[]}"
            })
    void aUnitContentThatIsNotAListIs400(String body) throws Exception {
        importDraft().andExpect(status().isCreated());
        expectProblem(send(put(UNIT_CONTENT), body), 400, "VALIDATION_FAILED");
        assertThat(this.store.entries.get("unit-1:unit:unit-1").revision()).isEqualTo(1);
    }

    @Test
    void theUnitContentOfAUnitWithoutDraftIs404() throws Exception {
        expectProblem(
                send(put(UNIT_CONTENT), "{\"revision\":1,\"usefulExpressions\":[],\"badges\":[]}"),
                404,
                "DRAFT_NOT_FOUND");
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
            for (AbstractMockHttpServletRequestBuilder<?> request : allTeamRoutes()) {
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
