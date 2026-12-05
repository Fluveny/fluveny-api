package com.fluveny.fluveny_backend.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.PronounSet;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.metrics.EventType;
import com.fluveny.fluveny_backend.metrics.infrastructure.Event;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.security.SessionCookie;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyResponse;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyResponseStore;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * As rotas da pesquisa de satisfação (história 3.10), sem Mongo: {@code users}, {@code sessions} e
 * {@code events} em memória ({@link InMemoryAccounts}) e {@code survey_responses} também, com a
 * mesma unicidade por {@code userId} do índice e a gravação desfeita no rollback. A atomicidade com
 * o evento e o índice real ficam no {@code SurveyMongoIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, SurveyRoutesTest.InMemorySurvey.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class SurveyRoutesTest {

    private static final String SURVEY = "/api/v1/students/me/survey";

    private static final String VALID = "{\"confidence\":4,\"overall\":5,\"comment\":\" Great \"}";

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private InMemorySurvey survey;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    private String userId;

    private UUID metricsId;

    private String token;

    /** {@code survey_responses} em memória, com a chave única do índice. */
    @TestConfiguration(proxyBeanMethods = false)
    static class InMemorySurvey {

        final Map<String, SurveyResponse> responses = new ConcurrentHashMap<>();

        @Bean
        @Primary
        SurveyResponseStore inMemorySurveyResponses() {
            return new SurveyResponseStore() {
                @Override
                public boolean insert(SurveyResponse response) {
                    if (InMemorySurvey.this.responses.putIfAbsent(response.userId(), response)
                            != null) {
                        return false;
                    }
                    if (TransactionSynchronizationManager.isSynchronizationActive()) {
                        // Como a transação do Mongo: o rollback desfaz a gravação.
                        TransactionSynchronizationManager.registerSynchronization(
                                new TransactionSynchronization() {
                                    @Override
                                    public void afterCompletion(int status) {
                                        if (status == STATUS_ROLLED_BACK) {
                                            InMemorySurvey.this.responses.remove(
                                                    response.userId(), response);
                                        }
                                    }
                                });
                    }
                    return true;
                }

                @Override
                public Optional<SurveyResponse> find(String userId) {
                    return Optional.ofNullable(InMemorySurvey.this.responses.get(userId));
                }

                @Override
                public void deleteAllFor(String userId) {
                    InMemorySurvey.this.responses.remove(userId);
                }
            };
        }
    }

    @BeforeEach
    void setUp() {
        this.accounts.clear();
        this.survey.responses.clear();
        this.metricsId = UUID.randomUUID();
        this.userId =
                this.users
                        .insert(
                                new User(
                                        null,
                                        "ana." + UUID.randomUUID() + "@example.com",
                                        "$2a$10$naoUsadoNestesTestes",
                                        LocalDate.of(1995, 5, 20),
                                        Role.STUDENT,
                                        AccountStatus.ACTIVE,
                                        this.metricsId,
                                        "Ana Secreta",
                                        PronounSet.SHE,
                                        "0.1",
                                        "0.2",
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        null,
                                        null,
                                        null))
                        .orElseThrow();
        this.token = this.sessions.create(this.userId, Role.STUDENT).token();
    }

    private ResultActions answer(String body) throws Exception {
        return this.mvc.perform(
                post(SURVEY)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions surveyStatus() throws Exception {
        return this.mvc.perform(
                get(SURVEY).header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token));
    }

    private List<Event> surveyEvents() {
        synchronized (this.accounts.events) {
            return this.accounts.events.stream()
                    .filter(event -> event.type() == EventType.SURVEY_ANSWERED)
                    .toList();
        }
    }

    @Test
    void anAnswerIsStoredStrippedAndPublishesOnlyTheScores() throws Exception {
        answer(VALID)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.answered").value(true))
                .andExpect(jsonPath("$.data.answeredAt").isNotEmpty());

        SurveyResponse stored = this.survey.responses.get(this.userId);
        assertThat(stored.confidence()).isEqualTo(4);
        assertThat(stored.overall()).isEqualTo(5);
        assertThat(stored.comment()).isEqualTo("Great");
        assertThat(stored.answeredAt()).isNotNull();

        List<Event> events = surveyEvents();
        assertThat(events).hasSize(1);
        Event event = events.getFirst();
        assertThat(event.metricsId()).isEqualTo(this.metricsId.toString());
        assertThat(event.confidence()).isEqualTo(4);
        assertThat(event.overall()).isEqualTo(5);
        assertThat(event.deviceId()).isNull();
        assertThat(event.unitKey()).isNull();
        assertThat(event.versionId()).isNull();
        assertThat(event.activityKey()).isNull();
        assertThat(event.stageKey()).isNull();
        assertThat(event.outcome()).isNull();
        assertThat(event.studyTimeMs()).isNull();
        assertThat(event.toString()).doesNotContain("Great", this.userId, "Ana", "@example.com");
    }

    @Test
    void aMissingOrBlankCommentIsAbsent() throws Exception {
        answer("{\"confidence\":1,\"overall\":2}").andExpect(status().isCreated());
        assertThat(this.survey.responses.get(this.userId).comment()).isNull();

        this.survey.responses.clear();
        answer("{\"confidence\":1,\"overall\":2,\"comment\":\"   \\n \"}")
                .andExpect(status().isCreated());
        assertThat(this.survey.responses.get(this.userId).comment()).isNull();

        this.survey.responses.clear();
        answer("{\"confidence\":1,\"overall\":2,\"comment\":null}").andExpect(status().isCreated());
        assertThat(this.survey.responses.get(this.userId).comment()).isNull();
    }

    @Test
    void aCommentOfExactly1000CharactersIsAccepted() throws Exception {
        String comment = "a".repeat(1000);
        answer("{\"confidence\":3,\"overall\":3,\"comment\":\"" + comment + "\"}")
                .andExpect(status().isCreated());
        assertThat(this.survey.responses.get(this.userId).comment()).isEqualTo(comment);
    }

    @Test
    void theSecondAnswerIs409AndChangesNothing() throws Exception {
        answer(VALID).andExpect(status().isCreated());
        answer("{\"confidence\":1,\"overall\":1,\"comment\":\"other\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_ALREADY_ANSWERED"));

        assertThat(this.survey.responses).hasSize(1);
        assertThat(this.survey.responses.get(this.userId).confidence()).isEqualTo(4);
        assertThat(this.survey.responses.get(this.userId).comment()).isEqualTo("Great");
        assertThat(surveyEvents()).hasSize(1);
    }

    @Test
    void parallelAnswersStoreOneResponseAndOneEvent() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return answer(VALID).andReturn().getResponse().getStatus();
                        }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
            assertThat(statuses.stream().filter(s -> s == 201)).hasSize(1);
            assertThat(statuses.stream().filter(s -> s == 409)).hasSize(threads - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(this.survey.responses).hasSize(1);
        assertThat(surveyEvents()).hasSize(1);
    }

    @Test
    void invalidBodiesAre400AndStoreNothing() throws Exception {
        List<String> bodies =
                List.of(
                        "{\"confidence\":0,\"overall\":5}",
                        "{\"confidence\":6,\"overall\":5}",
                        "{\"confidence\":4,\"overall\":0}",
                        "{\"confidence\":4,\"overall\":6}",
                        "{\"overall\":5}",
                        "{\"confidence\":4}",
                        "{\"confidence\":null,\"overall\":5}",
                        "{\"confidence\":\"four\",\"overall\":5}",
                        "{\"confidence\":4,\"overall\":5,\"comment\":\"" + "a".repeat(1001) + "\"}",
                        "{\"confidence\":4,\"overall\":5,\"userId\":\"someone\"}",
                        "{\"confidence\":4,\"overall\":5,\"unitKey\":\"unit-1\"}",
                        "{}",
                        "[]");
        for (String body : bodies) {
            answer(body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(this.survey.responses).isEmpty();
        assertThat(surveyEvents()).isEmpty();
    }

    @Test
    void theStatusIsFalseBeforeAndTrueAfter() throws Exception {
        surveyStatus()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(false))
                .andExpect(jsonPath("$.data.answeredAt").doesNotExist());

        answer(VALID).andExpect(status().isCreated());

        surveyStatus()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(true))
                .andExpect(jsonPath("$.data.answeredAt").isNotEmpty())
                .andExpect(jsonPath("$.data.comment").doesNotExist())
                .andExpect(jsonPath("$.data.confidence").doesNotExist());
    }

    @Test
    void theOwnerComesOnlyFromTheSession() throws Exception {
        answer(VALID).andExpect(status().isCreated());
        UUID otherMetrics = UUID.randomUUID();
        String other =
                this.users
                        .insert(
                                new User(
                                        null,
                                        "bia." + UUID.randomUUID() + "@example.com",
                                        "$2a$10$naoUsadoNestesTestes",
                                        LocalDate.of(1990, 1, 1),
                                        Role.STUDENT,
                                        AccountStatus.ACTIVE,
                                        otherMetrics,
                                        null,
                                        null,
                                        "0.1",
                                        "0.2",
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        null,
                                        null,
                                        null))
                        .orElseThrow();
        String otherToken = this.sessions.create(other, Role.STUDENT).token();

        this.mvc
                .perform(get(SURVEY).header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(false));
        this.mvc
                .perform(
                        post(SURVEY)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"confidence\":2,\"overall\":3}"))
                .andExpect(status().isCreated());

        assertThat(this.survey.responses).containsOnlyKeys(this.userId, other);
        assertThat(surveyEvents())
                .extracting(Event::metricsId)
                .containsExactly(this.metricsId.toString(), otherMetrics.toString());
    }

    @Test
    void aTeamSessionIsRefusedOnBothRoutes() throws Exception {
        String staff =
                this.users
                        .insert(
                                new User(
                                        null,
                                        "equipe." + UUID.randomUUID() + "@example.com",
                                        "$2a$10$naoUsadoNestesTestes",
                                        LocalDate.of(1990, 1, 1),
                                        Role.CONTENT_CREATOR,
                                        AccountStatus.ACTIVE,
                                        null,
                                        null,
                                        null,
                                        "0.1",
                                        "0.2",
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        Instant.parse("2026-12-03T12:00:00Z"),
                                        null,
                                        null,
                                        null))
                        .orElseThrow();
        String staffToken = this.sessions.create(staff, Role.CONTENT_CREATOR).token();

        this.mvc
                .perform(get(SURVEY).header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        this.mvc
                .perform(
                        post(SURVEY)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(VALID))
                .andExpect(status().isForbidden());

        assertThat(this.survey.responses).isEmpty();
        assertThat(surveyEvents()).isEmpty();
    }

    @Test
    void withoutSessionBothRoutesAre401() throws Exception {
        this.mvc.perform(get(SURVEY)).andExpect(status().isUnauthorized());
        this.mvc
                .perform(post(SURVEY).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnauthorized());
        assertThat(this.survey.responses).isEmpty();
    }

    @Test
    void theCookieWriteRequiresTheClientHeader() throws Exception {
        Cookie cookie = new Cookie(SessionCookie.NAME, this.token);
        this.mvc
                .perform(
                        post(SURVEY)
                                .cookie(cookie)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(VALID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CLIENT_HEADER_REQUIRED"));
        assertThat(this.survey.responses).isEmpty();

        this.mvc
                .perform(
                        post(SURVEY)
                                .cookie(cookie)
                                .header("X-Fluveny-Client", "web")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(VALID))
                .andExpect(status().isCreated());
        this.mvc.perform(get(SURVEY).cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    void aFailingEventIs500() throws Exception {
        this.accounts.failEvents = true;
        answer(VALID)
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.detail")
                                .value(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.containsString("events"))));
        assertThat(surveyEvents()).isEmpty();
        assertThat(this.survey.responses).isEmpty();

        this.accounts.failEvents = false;
        answer(VALID).andExpect(status().isCreated());
    }
}
