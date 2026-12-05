package com.fluveny.fluveny_backend.learning.preview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.learning.student.ActivityResultStore;
import com.fluveny.fluveny_backend.learning.student.BadgeStore;
import com.fluveny.fluveny_backend.learning.student.UnitProgressStore;
import com.fluveny.fluveny_backend.learning.visitor.VisitorAttemptStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A prévia da equipe em homologação (história 4.4, {@code
 * fluveny.preview.include-unpublished=true}): a matriz de I/O da spec, a autorização e o "nada
 * gravado". As coleções de gravação de {@code learning} são mocks sem nenhuma interação permitida;
 * {@code events} fica em memória e as publicações de evento de aplicação são gravadas pelo {@link
 * ApplicationEvents}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({InMemoryAccounts.class, PreviewTestSupport.InMemoryContent.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.preview.include-unpublished=true"
        })
class PreviewRoutesTest extends PreviewTestSupport {

    @MockitoBean ActivityResultStore results;

    @MockitoBean UnitProgressStore progress;

    @MockitoBean BadgeStore badges;

    @MockitoBean VisitorAttemptStore visitorAttempts;

    @Autowired ApplicationEvents applicationEvents;

    /**
     * Nada em {@code activity_results}, {@code unit_progress}, {@code badges}, {@code
     * visitor_attempts}, {@code events}, nem evento de aplicação do Fluveny.
     */
    private void assertNothingRecorded() {
        verifyNoInteractions(this.results, this.progress, this.badges, this.visitorAttempts);
        assertThat(this.accounts.events).isEmpty();
        assertThat(
                        this.applicationEvents.stream()
                                .map(event -> event.getClass().getName())
                                .filter(name -> name.startsWith("com.fluveny"))
                                .toList())
                .isEmpty();
    }

    // --- Listar em homologação ---

    @Test
    void listsPublishedAndCandidateNewestFirst() throws Exception {
        this.mvc
                .perform(asStaff(get(UNITS), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].order").value(1))
                .andExpect(jsonPath("$.data[0].title").exists())
                .andExpect(jsonPath("$.data[0].versions.length()").value(2))
                .andExpect(jsonPath("$.data[0].versions[0].versionId").value(this.candidateId))
                .andExpect(jsonPath("$.data[0].versions[0].published").value(false))
                .andExpect(
                        jsonPath("$.data[0].versions[0].createdAt").value(CANDIDATE_AT.toString()))
                .andExpect(jsonPath("$.data[0].versions[1].versionId").value(this.publishedId))
                .andExpect(jsonPath("$.data[0].versions[1].published").value(true));
    }

    @Test
    void opensTheCandidateWithEverySecret() throws Exception {
        JsonNode data =
                json(this.mvc
                                .perform(asStaff(get(versionPath(this.candidateId)), this.creator))
                                .andExpect(status().isOk()))
                        .get("data");
        assertThat(data.get("versionId").asString()).isEqualTo(this.candidateId);
        assertThat(data.get("unitKey").asString()).isEqualTo("unit-1");
        assertThat(data.get("published").asBoolean()).isFalse();
        assertThat(data.get("stages")).hasSize(2);
        JsonNode first = data.get("stages").get(0);
        assertThat(first.get("stageKey").asString()).isEqualTo("s1-meet-alex");
        JsonNode greetings = first.get("activities").get(0);
        assertThat(greetings.get("activityKey").asString()).isEqualTo("s1-greetings");
        assertThat(greetings.at("/items/1/correctOptionKey").asString()).isEqualTo("yes");
        assertThat(greetings.at("/items/1/justification/she").asString())
                .isEqualTo("She **is** a student.");
        JsonNode stage2 = data.get("stages").get(1).get("activities");
        assertThat(stage2.get(stage2.size() - 3).get("activityKey").asString())
                .isEqualTo("s2-note");
        assertThat(data.get("usefulExpressions").isArray()).isTrue();
    }

    @Test
    void opensThePublishedMarkedAsPublished() throws Exception {
        this.mvc
                .perform(asStaff(get(versionPath(this.publishedId)), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.published").value(true));
    }

    @Test
    void unknownVersionIsNotFoundAndMalformedIdIsInvalid() throws Exception {
        expectProblem(
                this.mvc.perform(
                        asStaff(get(versionPath("sha256:" + "0".repeat(64))), this.creator)),
                404,
                "UNIT_VERSION_NOT_FOUND");
        expectProblem(
                this.mvc.perform(asStaff(get(versionPath("sha256:xyz")), this.creator)),
                400,
                "INVALID_ID");
    }

    // --- Corrigir na prévia ---

    @Test
    void gradesTheRightAnswerWithExpectedAndZeroXpAndRecordsNothing() throws Exception {
        attempt(this.candidateId, allRight())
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
    void wrongAnswerAlsoShowsTheExpectedAnswer() throws Exception {
        attempt(
                        this.publishedId,
                        choice(
                                "s1-greetings",
                                "s1-greetings-hello",
                                "goodbye",
                                "s1-greetings-pronoun",
                                "yes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(50))
                .andExpect(jsonPath("$.data.items[0].correct").value(false))
                .andExpect(
                        jsonPath("$.data.expected.items[0].optionKey")
                                .value("nice-to-meet-you-too"))
                .andExpect(jsonPath("$.data.xpAwarded").value(0));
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

    /**
     * O App troca o nome e o país das Variáveis da prévia pelos tokens antes de enviar ("Ana" vira
     * {@code {name}}), como na Tentativa do Aluno; o resto das Variáveis e o pronome vão ao
     * corretor.
     */
    @Test
    void gradesWithTheVariablesAndPronounSent() throws Exception {
        attempt(this.publishedId, withVars(speech("Hi Alex, I'm {name}."), "Ana", "SHE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100))
                .andExpect(jsonPath("$.data.expected.transcript").value("Hi Alex, I'm {name}."));
        attempt(this.publishedId, withVars(typedGaps("I'm", "{name}"), "Ana", "SHE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100))
                .andExpect(jsonPath("$.data.expected.items[1].value").value("{name}"));
        // Um nome que não é o das Variáveis não vira token: a lacuna fica errada.
        attempt(this.publishedId, withVars(typedGaps("I'm", "Taylor"), "Ana", "SHE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].correct").value(false));
        assertNothingRecorded();
    }

    /** As escolhas (avatar e gostos) das Variáveis vão ao corretor: a mesma regra do Aluno. */
    /** As Lacunas {@code s1-complete-gaps} da candidata, pelo banco: o texto de cada palavra. */
    private static ObjectNode completeGaps(String is, String name) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", "s1-complete-gaps");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "gaps");
        answer.putArray("items")
                .add(
                        MAPPER.createObjectNode()
                                .put("itemKey", "s1-complete-gaps-im")
                                .put("value", "I'm"))
                .add(
                        MAPPER.createObjectNode()
                                .put("itemKey", "s1-complete-gaps-is")
                                .put("value", is))
                .add(
                        MAPPER.createObjectNode()
                                .put("itemKey", "s1-complete-gaps-name")
                                .put("value", name));
        return body;
    }

    /**
     * A mesma resposta muda de veredito com o Conjunto de pronomes enviado ("is" só com he/she).
     */
    @Test
    void theVerdictFollowsThePronounSetSent() throws Exception {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("activityKey", "s2-build-pronoun");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "build");
        answer.putArray("blocks").add("subject").add("is").add("happy");
        attempt(this.candidateId, withVars(body.deepCopy(), "Ana", "HE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100));
        attempt(this.candidateId, withVars(body.deepCopy(), "Ana", "THEY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(0))
                .andExpect(jsonPath("$.data.expected.blocks[1]").value("are"));
        // As Lacunas aceitam as três variantes; o expected segue o pronome enviado.
        attempt(this.candidateId, withVars(completeGaps("is", "{name}"), "Ana", "THEY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expected.items[1].value").value("are"));
        assertNothingRecorded();
    }

    /** A mesma resposta muda de veredito com uma escolha do avatar nas Variáveis enviadas. */
    @Test
    void theVerdictFollowsTheAvatarChoiceSent() throws Exception {
        attempt(this.candidateId, withVars(completeGaps("are", "{name}"), "Ana", "THEY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[2].correct").value(true));
        ObjectNode withAvatar = withVars(completeGaps("are", "{name}"), "Ana", "THEY");
        ((ObjectNode) withAvatar.get("vars")).put("avatar.hair", "curly");
        attempt(this.candidateId, withAvatar)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[2].correct").value(false))
                .andExpect(jsonPath("$.data.expected.items[2].value").value("{avatar.hair}"));
        assertNothingRecorded();
    }

    /** Uma Unidade com versão ilegível fica fora da lista, com o log; as outras seguem. */
    @Test
    void anUnreadableUnitIsSkippedWithoutFailingTheList() throws Exception {
        String broken = "sha256:" + "b".repeat(64);
        this.content.put(
                new com.fluveny.fluveny_backend.content.publication.UnitVersion(
                        broken, "unit-broken", 1, 2, "{ isto não é JSON", PUBLISHED_AT));
        this.content.point("unit-broken", broken);
        this.mvc
                .perform(asStaff(get(UNITS), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].order").value(1));
    }

    @Test
    void choiceVariablesReachTheGrader() {
        assertThat(
                        UnitPreview.graded(
                                java.util.Map.of(
                                        "name",
                                        "Ana",
                                        "country",
                                        "Brazil",
                                        "avatar.hair",
                                        "curly",
                                        "likes.coffee",
                                        "like")))
                .containsOnlyKeys("avatar.hair", "likes.coffee");
    }

    @Test
    void pronounSetOutsideTheEnumIsInvalid() throws Exception {
        ObjectNode body = allRight();
        body.put("pronounSet", "IT");
        expectProblem(attempt(this.publishedId, body), 400, "VALIDATION_FAILED");
    }

    // --- Tipo expositivo e corpo ---

    @ParameterizedTest
    @ValueSource(strings = {"s2-note", "s1-hi-alex"})
    void expositoryTypeIsInvalidAnswer(String activityKey) throws Exception {
        expectProblem(
                attempt(this.candidateId, choice(activityKey, "x", "y")), 400, "INVALID_ANSWER");
        assertNothingRecorded();
    }

    @Test
    void activityOutsideTheVersionIsNotFound() throws Exception {
        // A Leitura s2-note só existe na candidata.
        expectProblem(attempt(this.publishedId, choice("s2-note", "x", "y")), 404, "NOT_FOUND");
    }

    @Test
    void unknownFieldIsRejected() throws Exception {
        ObjectNode body = allRight();
        body.put("deviceId", "00000000-0000-0000-0000-000000000000");
        expectProblem(attempt(this.publishedId, body), 400, "VALIDATION_FAILED");
    }

    @Test
    void unknownVersionOnAttemptIsNotFound() throws Exception {
        expectProblem(
                attempt("sha256:" + "1".repeat(64), allRight()), 404, "UNIT_VERSION_NOT_FOUND");
    }

    // --- Autorização ---

    @Test
    void anonymousIsUnauthorized() throws Exception {
        expectProblem(this.mvc.perform(get(UNITS)), 401, "UNAUTHENTICATED");
        expectProblem(this.mvc.perform(get(versionPath(this.publishedId))), 401, "UNAUTHENTICATED");
        expectProblem(attempt(this.publishedId, allRight(), null), 401, "UNAUTHENTICATED");
    }

    @Test
    void studentIsForbidden() throws Exception {
        String student = session(Role.STUDENT, AccountStatus.ACTIVE);
        expectProblem(this.mvc.perform(asStaff(get(UNITS), student)), 403, "ACCESS_DENIED");
        expectProblem(
                this.mvc.perform(asStaff(get(versionPath(this.publishedId)), student)),
                403,
                "ACCESS_DENIED");
        expectProblem(attempt(this.publishedId, allRight(), student), 403, "ACCESS_DENIED");
    }

    @Test
    void administratorInherits() throws Exception {
        String admin = session(Role.ADMIN, AccountStatus.ACTIVE);
        this.mvc.perform(asStaff(get(UNITS), admin)).andExpect(status().isOk());
        attempt(this.publishedId, allRight(), admin).andExpect(status().isOk());
    }

    @Test
    void deactivatedStaffIsUnauthorized() throws Exception {
        String gone = session(Role.CONTENT_CREATOR, AccountStatus.DEACTIVATED);
        expectProblem(this.mvc.perform(asStaff(get(UNITS), gone)), 401, "ACCOUNT_DEACTIVATED");
    }

    @Test
    void cookieWriteWithoutClientHeaderIsForbidden() throws Exception {
        expectProblem(
                this.mvc.perform(
                        post(attemptsPath(this.publishedId))
                                .cookie(new Cookie("fluveny_session", this.creator))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(allRight().toString())),
                403,
                "CLIENT_HEADER_REQUIRED");
        assertNothingRecorded();
    }
}
