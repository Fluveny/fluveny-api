package com.fluveny.fluveny_backend.learning.preview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.content.draft.DraftKind;
import com.fluveny.fluveny_backend.content.draft.UnitDraftEntry;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.learning.student.ActivityResultStore;
import com.fluveny.fluveny_backend.learning.student.BadgeStore;
import com.fluveny.fluveny_backend.learning.student.UnitProgressStore;
import com.fluveny.fluveny_backend.learning.visitor.VisitorAttemptStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A prévia do rascunho (história 8.8): a matriz de I/O da spec, a autorização e o "nada gravado",
 * sem Mongo. O rascunho de {@code unit-1} entra pela importação do {@link UnitDrafts} (a fixture
 * publicada) num {@code unit_drafts} em memória que conta as escritas; as coleções de gravação de
 * {@code learning} são mocks sem nenhuma interação permitida.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({
    InMemoryAccounts.class,
    PreviewTestSupport.InMemoryContent.class,
    PreviewDraftRoutesTest.Drafts.class
})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.preview.include-unpublished=true",
            "fluveny.content.drafts-enabled=true"
        })
class PreviewDraftRoutesTest extends PreviewTestSupport {

    static final String DRAFT = BASE + "/drafts/unit-1";

    static final String DRAFT_ATTEMPTS = DRAFT + "/attempts";

    @MockitoBean ActivityResultStore results;

    @MockitoBean UnitProgressStore progress;

    @MockitoBean BadgeStore badges;

    @MockitoBean VisitorAttemptStore visitorAttempts;

    @Autowired ApplicationEvents applicationEvents;

    @Autowired InMemoryDraftStore drafts;

    @Autowired UnitDrafts unitDrafts;

    @TestConfiguration(proxyBeanMethods = false)
    static class Drafts {

        @Bean
        @Primary
        InMemoryDraftStore inMemoryDraftStore() {
            return new InMemoryDraftStore();
        }
    }

    /**
     * {@code unit_drafts} em memória. Só a importação e as leituras: toda escrita do editor falha o
     * teste, e {@link #writes} conta as gravações depois da importação.
     */
    static class InMemoryDraftStore implements UnitDraftStore {

        final Map<String, UnitDraftEntry> entries = new ConcurrentHashMap<>();

        int writes;

        @Override
        public synchronized boolean insertAll(List<UnitDraftEntry> list) {
            this.writes++;
            if (list.stream().anyMatch(entry -> this.entries.containsKey(entry.id()))) {
                return false;
            }
            list.forEach(entry -> this.entries.put(entry.id(), entry));
            return true;
        }

        @Override
        public List<UnitDraftEntry> findByUnit(String unitKey) {
            return this.entries.values().stream()
                    .filter(entry -> entry.unitKey().equals(unitKey))
                    .toList();
        }

        @Override
        public List<UnitDraftEntry> findUnits() {
            return this.entries.values().stream()
                    .filter(entry -> entry.kind() == DraftKind.UNIT)
                    .toList();
        }

        @Override
        public Optional<UnitDraftEntry> findById(String id) {
            return Optional.ofNullable(this.entries.get(id));
        }

        @Override
        public boolean exists(String unitKey) {
            return this.entries.values().stream().anyMatch(e -> e.unitKey().equals(unitKey));
        }

        @Override
        public Optional<UnitDraftEntry> updateIfRevision(
                String id, long revision, String json, String updatedBy, Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        @Override
        public Optional<UnitDraftEntry> updateMediaIfRevision(
                String id, long revision, String media, String updatedBy, Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        @Override
        public Optional<UnitDraftEntry> insertStage(
                UnitDraftEntry stage,
                long unitRevision,
                String unitJson,
                String updatedBy,
                Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        @Override
        public StageRemoval removeStage(
                String unitKey,
                String stageKey,
                long stageRevision,
                List<String> activityKeys,
                long unitRevision,
                String unitJson,
                String updatedBy,
                Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        @Override
        public Optional<UnitDraftEntry> insertActivity(
                UnitDraftEntry activity,
                String stageKey,
                long stageRevision,
                String stageJson,
                String updatedBy,
                Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        @Override
        public ActivityRemoval removeActivity(
                String unitKey,
                String stageKey,
                String activityKey,
                long activityRevision,
                long stageRevision,
                String stageJson,
                String updatedBy,
                Instant updatedAt) {
            throw new AssertionError("A prévia não grava no rascunho.");
        }

        /** Troca uma parte direto, como se o editor tivesse gravado (revisão + 1). */
        void replace(String id, java.util.function.UnaryOperator<JsonNode> change) {
            UnitDraftEntry entry = this.entries.get(id);
            JsonNode json = change.apply(MAPPER.readTree(entry.json()));
            this.entries.put(
                    id,
                    new UnitDraftEntry(
                            entry.unitKey(),
                            entry.kind(),
                            entry.key(),
                            MAPPER.writeValueAsString(json),
                            entry.media(),
                            entry.revision() + 1,
                            "editor",
                            entry.updatedAt()));
        }

        /** Muda só a hora da última gravação de uma parte. */
        void touch(String id, Instant updatedAt) {
            UnitDraftEntry entry = this.entries.get(id);
            this.entries.put(
                    id,
                    new UnitDraftEntry(
                            entry.unitKey(),
                            entry.kind(),
                            entry.key(),
                            entry.json(),
                            entry.media(),
                            entry.revision(),
                            entry.updatedBy(),
                            updatedAt));
        }

        /** Grava uma Atividade nova no fim do Estágio, como o editor (o Estágio sobe a revisão). */
        void addActivity(String unitKey, String stageKey, ObjectNode activity) {
            String activityKey = activity.get("activityKey").asString();
            UnitDraftEntry entry =
                    new UnitDraftEntry(
                            unitKey,
                            DraftKind.ACTIVITY,
                            activityKey,
                            MAPPER.writeValueAsString(activity),
                            null,
                            1,
                            "editor",
                            Instant.now());
            this.entries.put(entry.id(), entry);
            replace(
                    UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey),
                    json -> {
                        ((ArrayNode) json.get("activities")).add(activityKey);
                        return json;
                    });
        }

        /** Troca o catálogo de mídia da Unidade, sem mudar a revisão. */
        void media(String unitKey, JsonNode catalog) {
            String id = UnitDraftEntry.id(unitKey, DraftKind.UNIT, unitKey);
            UnitDraftEntry entry = this.entries.get(id);
            this.entries.put(
                    id,
                    new UnitDraftEntry(
                            entry.unitKey(),
                            entry.kind(),
                            entry.key(),
                            entry.json(),
                            MAPPER.writeValueAsString(catalog),
                            entry.revision(),
                            entry.updatedBy(),
                            entry.updatedAt()));
        }
    }

    static final String UNIT_ID = UnitDraftEntry.id("unit-1", DraftKind.UNIT, "unit-1");

    /**
     * A Fala {@code s1-your-turn}, quinta Atividade do Estágio 1: o {@code prompt} é obrigatório.
     */
    static final String YOUR_TURN_ID =
            UnitDraftEntry.id("unit-1", DraftKind.ACTIVITY, "s1-your-turn");

    static final String GREETINGS_ID =
            UnitDraftEntry.id("unit-1", DraftKind.ACTIVITY, "s1-greetings");

    @BeforeEach
    void importDraft() throws Exception {
        this.drafts.entries.clear();
        this.drafts.writes = 0;
        if (!this.unitDrafts.enabled()) {
            return;
        }
        assertThat(this.unitDrafts.importBundle("unit-1", validBundle()).created()).isTrue();
        this.drafts.writes = 0;
    }

    private void assertNothingRecorded() {
        verifyNoInteractions(this.results, this.progress, this.badges, this.visitorAttempts);
        assertThat(this.accounts.events).isEmpty();
        assertThat(this.drafts.writes).isZero();
        assertThat(
                        this.applicationEvents.stream()
                                .map(event -> event.getClass().getName())
                                .filter(name -> name.startsWith("com.fluveny"))
                                .toList())
                .isEmpty();
    }

    private long unitRevision() {
        return this.drafts.entries.get(UNIT_ID).revision();
    }

    ResultActions draftAttempt(JsonNode body) throws Exception {
        return draftAttempt(body, this.creator);
    }

    ResultActions draftAttempt(JsonNode body, String token) throws Exception {
        MockHttpServletRequestBuilder request =
                post(DRAFT_ATTEMPTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString());
        return this.mvc.perform((token == null) ? request : asStaff(request, token));
    }

    /**
     * O corpo com as revisões que a prévia aberta agora mostraria: a da Unidade e a da Atividade (1
     * se ela não está no rascunho).
     */
    private ObjectNode withRevision(ObjectNode body) {
        UnitDraftEntry activity =
                this.drafts.entries.get(
                        UnitDraftEntry.id(
                                "unit-1", DraftKind.ACTIVITY, body.get("activityKey").asString()));
        return body.put("draftRevision", unitRevision())
                .put("activityRevision", (activity == null) ? 1 : activity.revision());
    }

    private JsonNode openDraft() throws Exception {
        return json(this.mvc.perform(asStaff(get(DRAFT), this.creator)).andExpect(status().isOk()))
                .get("data");
    }

    // --- Abrir ---

    @Test
    void opensTheImportedDraftLikeThePublishedVersion() throws Exception {
        JsonNode version =
                json(this.mvc
                                .perform(asStaff(get(versionPath(this.publishedId)), this.creator))
                                .andExpect(status().isOk()))
                        .get("data");
        JsonNode draft =
                json(this.mvc.perform(asStaff(get(DRAFT), this.creator)).andExpect(status().isOk()))
                        .get("data");
        assertThat(draft.has("versionId")).isTrue();
        assertThat(draft.get("versionId").isNull()).isTrue();
        assertThat(draft.get("draftRevision").asLong()).isEqualTo(1);
        assertThat(draft.get("published").asBoolean()).isFalse();
        assertThat(draft.get("unitKey")).isEqualTo(version.get("unitKey"));
        assertThat(draft.get("order")).isEqualTo(version.get("order"));
        assertThat(draft.get("title")).isEqualTo(version.get("title"));
        assertThat(draft.get("usefulExpressions")).isEqualTo(version.get("usefulExpressions"));
        assertThat(draft.get("media")).isEqualTo(version.get("media"));
        assertThat(draft.get("unitProblems")).isEmpty();
        // Os Estágios são os da versão, com problems vazio em cada Atividade.
        ArrayNode stages = (ArrayNode) draft.get("stages").deepCopy();
        for (JsonNode stage : stages) {
            for (JsonNode activity : stage.get("activities")) {
                assertThat(activity.get("problems")).isEmpty();
                assertThat(activity.get("draftRevision").asLong()).isEqualTo(1);
                ((ObjectNode) activity).remove("problems");
                ((ObjectNode) activity).remove("draftRevision");
            }
        }
        assertThat(stages).isEqualTo(version.get("stages"));
        assertThat(draft.at("/stages/0/activities/0/items/1/correctOptionKey").asString())
                .isEqualTo("yes");
        assertNothingRecorded();
    }

    @Test
    void activityWithoutPromptHasItsOwnProblemsAndTheRestIsNormal() throws Exception {
        this.drafts.replace(
                YOUR_TURN_ID,
                json -> {
                    ((ObjectNode) json).remove("prompt");
                    return json;
                });
        JsonNode draft =
                json(this.mvc.perform(asStaff(get(DRAFT), this.creator)).andExpect(status().isOk()))
                        .get("data");
        JsonNode yourTurn = draft.at("/stages/0/activities/4");
        assertThat(yourTurn.get("activityKey").asString()).isEqualTo("s1-your-turn");
        assertThat(yourTurn.has("prompt")).isFalse();
        assertThat(yourTurn.get("problems")).isNotEmpty();
        assertThat(yourTurn.get("problems").get(0).get("file").asString())
                .isEqualTo("units/unit-1/stages/s1-meet-alex.json");
        assertThat(yourTurn.get("problems").get(0).get("pointer").asString())
                .startsWith("/activities/4");
        assertThat(draft.at("/stages/0/activities/0/problems")).isEmpty();
        assertThat(draft.at("/stages/0/activities/5/problems")).isEmpty();
        assertThat(draft.get("unitProblems")).isEmpty();
        assertNothingRecorded();
    }

    @Test
    void brokenActivityStillOpensWithTheRawJson() throws Exception {
        this.drafts.replace(
                GREETINGS_ID,
                json -> {
                    ObjectNode broken = (ObjectNode) json;
                    broken.put("items", "not a list");
                    broken.put("xp", "ten");
                    return broken;
                });
        JsonNode greetings =
                json(this.mvc.perform(asStaff(get(DRAFT), this.creator)).andExpect(status().isOk()))
                        .get("data")
                        .at("/stages/0/activities/0");
        assertThat(greetings.get("items").asString()).isEqualTo("not a list");
        assertThat(greetings.get("problems")).isNotEmpty();
    }

    @Test
    void unitLevelProblemsGoToUnitProblems() throws Exception {
        this.drafts.replace(UNIT_ID, json -> ((ObjectNode) json).put("schemaVersion", "x"));
        JsonNode draft =
                json(this.mvc.perform(asStaff(get(DRAFT), this.creator)).andExpect(status().isOk()))
                        .get("data");
        assertThat(draft.get("unitProblems")).isNotEmpty();
        assertThat(draft.get("unitProblems").get(0).get("file").asString())
                .isEqualTo("units/unit-1/unit.json");
        assertThat(draft.get("draftRevision").asLong()).isEqualTo(2);
    }

    @Test
    void emptyStageAndUnitWithoutStagesAreEmpty() throws Exception {
        String stageId = UnitDraftEntry.id("unit-1", DraftKind.STAGE, "s2-where-from");
        this.drafts.replace(
                stageId, json -> ((ObjectNode) json).set("activities", MAPPER.createArrayNode()));
        this.mvc
                .perform(asStaff(get(DRAFT), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages.length()").value(2))
                .andExpect(jsonPath("$.data.stages[1].activities.length()").value(0));
        this.drafts.replace(
                UNIT_ID, json -> ((ObjectNode) json).set("stages", MAPPER.createArrayNode()));
        this.mvc
                .perform(asStaff(get(DRAFT), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages.length()").value(0));
    }

    @Test
    void remoteImageGoesToMediaAndBundledDoesNot() throws Exception {
        ObjectNode catalog = MAPPER.createObjectNode();
        catalog.putObject("flag-brazil")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/flag-brazil-abc.png")
                .put("alt", "The flag of Brazil");
        catalog.putObject("flag-japan").put("kind", "image").put("source", "bundled");
        catalog.putObject("badge-campus-explorer").put("kind", "image").put("source", "bundled");
        // Enviada pelo Painel e ainda sem uso: fica fora de media.
        catalog.putObject("image-unused")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/image-unused-abc.png")
                .put("alt", "Unused");
        this.drafts.media("unit-1", catalog);
        this.mvc
                .perform(asStaff(get(DRAFT), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(
                        jsonPath("$.data.media.flag-brazil.url")
                                .value(
                                        "https://media.example.com/media/unit-1/flag-brazil-abc.png"));
    }

    @Test
    void recordedVersionAlsoCarriesRemoteMedia() throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.get("media").get("flag-brazil"))
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/flag-brazil-abc.png");
        String versionId =
                this.publisher.publish("unit-1", bundle, false, TypeCheck.SKIP).versionId();
        this.mvc
                .perform(asStaff(get(versionPath(versionId)), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(
                        jsonPath("$.data.media.flag-brazil.url")
                                .value(
                                        "https://media.example.com/media/unit-1/flag-brazil-abc.png"));
        this.mvc
                .perform(asStaff(get(versionPath(this.publishedId)), this.creator))
                .andExpect(jsonPath("$.data.media.length()").value(0));
    }

    /** Uma versão gravada com uma imagem remote no catálogo que nada usa: fica fora de media. */
    @Test
    void recordedVersionLeavesOutUnusedRemoteMedia() throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.get("media").get("flag-brazil"))
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/flag-brazil-abc.png");
        ((ObjectNode) bundle.get("media"))
                .putObject("image-unused")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/image-unused-abc.png");
        String versionId = "sha256:" + "c".repeat(64);
        this.content.put(
                new com.fluveny.fluveny_backend.content.publication.UnitVersion(
                        versionId,
                        "unit-1",
                        1,
                        1,
                        MAPPER.writeValueAsString(bundle),
                        CANDIDATE_AT));
        this.mvc
                .perform(asStaff(get(versionPath(versionId)), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.media.flag-brazil.url").exists());
    }

    @Test
    void updatedAtIsTheLastEditOfAnyPart() throws Exception {
        Instant later = Instant.parse("2027-01-02T03:04:05Z");
        this.drafts.touch(GREETINGS_ID, later);
        JsonNode draft = openDraft();
        assertThat(draft.get("updatedAt").asString()).isEqualTo(later.toString());
        assertThat(draft.get("createdAt").asString()).isEqualTo(later.toString());
        assertThat(Instant.parse(draft.get("updatedAt").asString()))
                .isAfter(this.drafts.entries.get(UNIT_ID).updatedAt());
    }

    @Test
    void malformedUsefulExpressionIsLeftOutWithItsProblem() throws Exception {
        this.drafts.replace(
                UNIT_ID,
                json -> {
                    ((ObjectNode) json.at("/usefulExpressions/1")).put("term", 5);
                    return json;
                });
        JsonNode draft = openDraft();
        assertThat(draft.get("usefulExpressions")).hasSize(1);
        assertThat(draft.at("/usefulExpressions/0/expressionKey").asString())
                .isEqualTo("nice-to-meet-you");
        assertThat(draft.get("unitProblems"))
                .anySatisfy(problem -> {
                    assertThat(problem.get("file").asString()).isEqualTo("units/unit-1/unit.json");
                    assertThat(problem.get("pointer").asString())
                            .startsWith("/usefulExpressions/1");
                });
    }

    @Test
    void malformedTitlesFallBackToTheKeys() throws Exception {
        this.drafts.replace(UNIT_ID, json -> ((ObjectNode) json).put("title", 5));
        String stageId = UnitDraftEntry.id("unit-1", DraftKind.STAGE, "s1-meet-alex");
        this.drafts.replace(stageId, json -> ((ObjectNode) json).put("title", 7));
        JsonNode draft = openDraft();
        assertThat(draft.get("title").asString()).isEqualTo("unit-1");
        assertThat(draft.at("/stages/0/title").asString()).isEqualTo("s1-meet-alex");
        assertThat(draft.at("/stages/1/title").isString()).isTrue();
    }

    /** A pendência do próprio Estágio vai para unitProblems, com o arquivo do Estágio. */
    @Test
    void stageLevelProblemGoesToUnitProblems() throws Exception {
        String stageId = UnitDraftEntry.id("unit-1", DraftKind.STAGE, "s1-meet-alex");
        this.drafts.replace(stageId, json -> ((ObjectNode) json).put("title", 7));
        JsonNode draft = openDraft();
        assertThat(draft.get("unitProblems"))
                .anySatisfy(problem -> {
                    assertThat(problem.get("file").asString())
                            .isEqualTo("units/unit-1/stages/s1-meet-alex.json");
                    assertThat(problem.get("pointer").asString()).startsWith("/title");
                });
        for (JsonNode stage : draft.get("stages")) {
            for (JsonNode activity : stage.get("activities")) {
                assertThat(activity.get("problems")).isEmpty();
            }
        }
    }

    @Test
    void repeatedActivityKeyHasProblemsInEveryOccurrenceAndIsNotGraded() throws Exception {
        String stageId = UnitDraftEntry.id("unit-1", DraftKind.STAGE, "s2-where-from");
        this.drafts.replace(
                stageId,
                json -> {
                    ((ArrayNode) json.get("activities")).add("s1-greetings");
                    return json;
                });
        JsonNode draft = openDraft();
        JsonNode first = draft.at("/stages/0/activities/0");
        JsonNode stage2 = draft.at("/stages/1/activities");
        JsonNode second = stage2.get(stage2.size() - 1);
        assertThat(first.get("activityKey").asString()).isEqualTo("s1-greetings");
        assertThat(second.get("activityKey").asString()).isEqualTo("s1-greetings");
        assertThat(first.get("problems")).isNotEmpty();
        assertThat(second.get("problems")).isNotEmpty();
        expectProblem(draftAttempt(withRevision(allRight())), 422, "PREVIEW_ACTIVITY_HAS_PROBLEMS");
        assertNothingRecorded();
    }

    @Test
    void unknownDraftIsNotFoundAndMalformedKeyIsInvalid() throws Exception {
        expectProblem(
                this.mvc.perform(asStaff(get(BASE + "/drafts/unit-9"), this.creator)),
                404,
                "DRAFT_NOT_FOUND");
        expectProblem(
                this.mvc.perform(asStaff(get(BASE + "/drafts/Unit_1"), this.creator)),
                400,
                "INVALID_ID");
    }

    // --- Responder ---

    @Test
    void gradesTheRightChoiceAndRecordsNothing() throws Exception {
        draftAttempt(withRevision(allRight()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("GRADED"))
                .andExpect(jsonPath("$.data.resultPct").value(100))
                .andExpect(jsonPath("$.data.xpAwarded").value(0))
                .andExpect(jsonPath("$.data.expected.type").value("choice"))
                .andExpect(
                        jsonPath("$.data.items[1].justification.she")
                                .value("She **is** a student."))
                .andExpect(jsonPath("$.data.receipt").doesNotExist())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        assertNothingRecorded();
    }

    @Test
    void wrongAnswerStillDisclosesExpected() throws Exception {
        draftAttempt(
                        withRevision(
                                choice(
                                        "s1-greetings",
                                        "s1-greetings-hello",
                                        "nice-to-meet-you-too",
                                        "s1-greetings-pronoun",
                                        "no")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(50))
                .andExpect(jsonPath("$.data.expected.type").value("choice"));
        assertNothingRecorded();
    }

    @Test
    void gradesTheCurrentDraftNotThePublishedVersion() throws Exception {
        // A opção certa muda no rascunho: a prévia corrige pelo rascunho.
        this.drafts.replace(
                GREETINGS_ID,
                json -> {
                    ((ObjectNode) json.at("/items/1")).put("correctOptionKey", "no");
                    return json;
                });
        draftAttempt(
                        withRevision(
                                choice(
                                        "s1-greetings",
                                        "s1-greetings-hello",
                                        "nice-to-meet-you-too",
                                        "s1-greetings-pronoun",
                                        "no")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100));
        assertNothingRecorded();
    }

    @Test
    void staleRevisionIsConflict() throws Exception {
        ObjectNode body = withRevision(allRight());
        this.drafts.replace(UNIT_ID, json -> json);
        expectProblem(draftAttempt(body), 409, "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.current.revision").value(2));
        assertNothingRecorded();
    }

    /** A Atividade mudou depois que a prévia abriu: a revisão da Unidade é a mesma, e dá 409. */
    @Test
    void activityEditedAfterOpeningIsConflict() throws Exception {
        long activityRevision = openDraft().at("/stages/0/activities/0/draftRevision").asLong();
        ObjectNode body = allRight();
        body.put("draftRevision", unitRevision()).put("activityRevision", activityRevision);
        this.drafts.replace(
                GREETINGS_ID,
                json -> {
                    ((ObjectNode) json.at("/items/1")).put("correctOptionKey", "no");
                    return json;
                });
        expectProblem(draftAttempt(body), 409, "DRAFT_CONFLICT")
                .andExpect(jsonPath("$.current.activityKey").value("s1-greetings"))
                .andExpect(jsonPath("$.current.revision").value(activityRevision + 1));
        assertNothingRecorded();
    }

    /** Prévia velha vence a Atividade desconhecida: abrir de novo resolve as duas. */
    @Test
    void staleRevisionWinsOverUnknownActivity() throws Exception {
        ObjectNode body = withRevision(choice("s2-note", "x", "y"));
        this.drafts.replace(UNIT_ID, json -> json);
        expectProblem(draftAttempt(body), 409, "DRAFT_CONFLICT");
        assertNothingRecorded();
    }

    @Test
    void brokenActivityAttemptIsUnprocessable() throws Exception {
        this.drafts.replace(GREETINGS_ID, json -> ((ObjectNode) json).put("items", "not a list"));
        expectProblem(draftAttempt(withRevision(allRight())), 422, "PREVIEW_ACTIVITY_HAS_PROBLEMS");
        assertNothingRecorded();
    }

    // --- Variáveis ---

    private static ObjectNode withVars(ObjectNode body, String name, String pronounSet) {
        body.putObject("vars").put("name", name).put("country", "Brazil");
        body.put("pronounSet", pronounSet);
        return body;
    }

    private static ObjectNode speech(String transcript) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", "s1-your-turn");
        body.putObject("answer").put("type", "speech").put("transcript", transcript);
        return body;
    }

    private static ObjectNode typedGaps(String im, String name) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", "s1-gaps-typed");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "gaps");
        answer.putArray("items")
                .add(MAPPER.createObjectNode().put("itemKey", "s1-gaps-typed-im").put("value", im))
                .add(
                        MAPPER.createObjectNode()
                                .put("itemKey", "s1-gaps-typed-name")
                                .put("value", name));
        return body;
    }

    /** Nome e país chegam como tokens, como na prévia da versão. */
    @Test
    void gradesWithTheVariablesSentAsTokens() throws Exception {
        draftAttempt(withRevision(withVars(speech("Hi Alex, I'm {name}."), "Ana", "SHE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100))
                .andExpect(jsonPath("$.data.expected.transcript").value("Hi Alex, I'm {name}."));
        draftAttempt(withRevision(withVars(typedGaps("I'm", "{name}"), "Ana", "SHE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100));
        draftAttempt(withRevision(withVars(typedGaps("I'm", "Taylor"), "Ana", "SHE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].correct").value(false));
        assertNothingRecorded();
    }

    /** O Montar Frase com variante de pronome no rascunho: o veredito segue o pronome enviado. */
    @Test
    void theVerdictFollowsThePronounSetSent() throws Exception {
        this.drafts.addActivity("unit-1", "s2-where-from", pronounBuild());
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", "s2-build-pronoun");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "build");
        answer.putArray("blocks").add("subject").add("is").add("happy");
        draftAttempt(withRevision(withVars(body.deepCopy(), "Ana", "SHE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100));
        draftAttempt(withRevision(withVars(body.deepCopy(), "Ana", "THEY")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(0))
                .andExpect(jsonPath("$.data.expected.blocks[1]").value("are"));
        assertNothingRecorded();
    }

    @Test
    void oversizedVarsAreRejected() throws Exception {
        ObjectNode body = withRevision(allRight());
        ObjectNode vars = body.putObject("vars");
        for (int i = 0; i <= PreviewAttempt.MAX_VARS; i++) {
            vars.put("likes.item" + i, "like");
        }
        expectProblem(draftAttempt(body), 400, "VALIDATION_FAILED");
        assertNothingRecorded();
    }

    @Test
    void activityWithProblemsIsUnprocessable() throws Exception {
        this.drafts.replace(
                YOUR_TURN_ID,
                json -> {
                    ((ObjectNode) json).remove("prompt");
                    return json;
                });
        expectProblem(
                draftAttempt(withRevision(choice("s1-your-turn", "x", "y"))),
                422,
                "PREVIEW_ACTIVITY_HAS_PROBLEMS");
        assertNothingRecorded();
    }

    @Test
    void expositoryTypeIsInvalidAnswer() throws Exception {
        expectProblem(
                draftAttempt(withRevision(choice("s1-hi-alex", "x", "y"))), 400, "INVALID_ANSWER");
        assertNothingRecorded();
    }

    @Test
    void answerOfAnotherTypeIsInvalidAnswer() throws Exception {
        expectProblem(
                draftAttempt(withRevision(choice("s1-your-turn", "x", "y"))),
                400,
                "INVALID_ANSWER");
        assertNothingRecorded();
    }

    @Test
    void activityOutsideTheDraftIsNotFound() throws Exception {
        expectProblem(draftAttempt(withRevision(choice("s2-note", "x", "y"))), 404, "NOT_FOUND");
        assertNothingRecorded();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deviceId", "attemptId"})
    void unknownFieldIsRejected(String field) throws Exception {
        ObjectNode body = withRevision(allRight());
        body.put(field, "x");
        expectProblem(draftAttempt(body), 400, "VALIDATION_FAILED");
        assertNothingRecorded();
    }

    @Test
    void missingRevisionIsRejected() throws Exception {
        expectProblem(draftAttempt(allRight()), 400, "VALIDATION_FAILED");
        ObjectNode withoutActivityRevision = withRevision(allRight());
        withoutActivityRevision.remove("activityRevision");
        expectProblem(draftAttempt(withoutActivityRevision), 400, "VALIDATION_FAILED");
        assertNothingRecorded();
    }

    // --- Autorização ---

    @Test
    void anonymousIsUnauthorized() throws Exception {
        expectProblem(this.mvc.perform(get(DRAFT)), 401, "UNAUTHENTICATED");
        expectProblem(draftAttempt(withRevision(allRight()), null), 401, "UNAUTHENTICATED");
        assertNothingRecorded();
    }

    @Test
    void studentIsForbidden() throws Exception {
        String student = session(Role.STUDENT, AccountStatus.ACTIVE);
        expectProblem(this.mvc.perform(asStaff(get(DRAFT), student)), 403, "ACCESS_DENIED");
        expectProblem(draftAttempt(withRevision(allRight()), student), 403, "ACCESS_DENIED");
        assertNothingRecorded();
    }

    @Test
    void administratorInherits() throws Exception {
        String admin = session(Role.ADMIN, AccountStatus.ACTIVE);
        this.mvc.perform(asStaff(get(DRAFT), admin)).andExpect(status().isOk());
        draftAttempt(withRevision(allRight()), admin).andExpect(status().isOk());
        assertNothingRecorded();
    }

    @Test
    void cookieWriteWithoutClientHeaderIsForbidden() throws Exception {
        expectProblem(
                this.mvc.perform(
                        post(DRAFT_ATTEMPTS)
                                .cookie(new Cookie("fluveny_session", this.creator))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(withRevision(allRight()).toString())),
                403,
                "CLIENT_HEADER_REQUIRED");
        assertNothingRecorded();
    }

    @Nested
    @TestPropertySource(properties = "fluveny.content.drafts-enabled=false")
    class Disabled {

        @Test
        void bothRoutesAreDisabled() throws Exception {
            expectProblem(
                    PreviewDraftRoutesTest.this.mvc.perform(
                            asStaff(get(DRAFT), PreviewDraftRoutesTest.this.creator)),
                    404,
                    "DRAFTS_DISABLED");
            expectProblem(
                    draftAttempt(allRight().put("draftRevision", 1).put("activityRevision", 1)),
                    404,
                    "DRAFTS_DISABLED");
        }

        @Test
        void studentIsStillForbidden() throws Exception {
            String student = session(Role.STUDENT, AccountStatus.ACTIVE);
            expectProblem(
                    PreviewDraftRoutesTest.this.mvc.perform(asStaff(get(DRAFT), student)),
                    403,
                    "ACCESS_DENIED");
        }
    }
}
