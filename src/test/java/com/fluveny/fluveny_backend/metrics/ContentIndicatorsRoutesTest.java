package com.fluveny.fluveny_backend.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.Passwords;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.MutableClock;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * A rota dos indicadores de conteúdo (história 5.2), sem Mongo: a matriz de autorização (anônimo
 * 401, {@code STUDENT} 403, {@code CONTENT_CREATOR} e {@code ADMIN} ok), os 400 do {@code unitKey}
 * e a montagem das colunas sobre consultas fixas (o abandono com o relógio parado). Os números
 * contra o Mongo ficam no {@link ContentIndicatorsMongoIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, ContentIndicatorsRoutesTest.Config.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class ContentIndicatorsRoutesTest {

    private static final String CONTENT = "/api/v1/metrics/content";

    private static final Instant NOW = Instant.parse("2026-12-05T15:00:00Z");

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Passwords passwords;

    @Autowired private Sessions sessions;

    @Autowired private FixedQueries queries;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.queries.units.clear();
        this.queries.completionRequests.clear();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(NOW);
        }

        @Bean
        @Primary
        FixedQueries fixedQueries() {
            return new FixedQueries();
        }
    }

    /**
     * Consultas fixas da {@code unit-1}: {@code act-a} iniciada por S1 (há 8 dias, a última dele) e
     * S2 (há 6 dias), duas primeiras corrigidas (150 pontos, uma com erro); {@code speak} com três
     * primeiras, duas puladas e uma com Extra Help; {@code visitor-only} só com Visitantes.
     */
    static class FixedQueries implements EventQueries {

        final List<String> units = new ArrayList<>();

        /** Os Alunos pedidos ao {@link #lastCompletions}, conferidos no teste. */
        final List<Collection<String>> completionRequests = new ArrayList<>();

        @Override
        public long count(EventType type, Instant from, Instant to, Map<String, Object> equals) {
            return 0;
        }

        @Override
        public long countHaving(EventType type, Instant from, Instant to, String field) {
            return 0;
        }

        @Override
        public long countDistinct(EventType type, Instant from, Instant to, String field) {
            return 0;
        }

        @Override
        public DaysPerStudent daysPerStudent(
                EventType type, Instant from, Instant to, ZoneId zone) {
            return new DaysPerStudent(0, 0);
        }

        @Override
        public List<Occurrence> registrations(Instant from, Instant to) {
            return List.of();
        }

        @Override
        public Map<String, List<Instant>> occurrences(
                EventType type, Collection<String> metricsIds, Instant from, Instant to) {
            return Map.of();
        }

        @Override
        public Map<Integer, Long> histogram(
                EventType type, Instant from, Instant to, String field) {
            return Map.of();
        }

        @Override
        public Map<String, Set<String>> startersByActivity(String unitKey) {
            this.units.add(unitKey);
            if (!"unit-1".equals(unitKey)) {
                return Map.of();
            }
            return Map.of(
                    "act-a", Set.of("S1", "S2"),
                    "speak", Set.of("S3"),
                    "visitor-only", Set.of());
        }

        @Override
        public Map<String, Completions> completionsByActivity(String unitKey) {
            if (!"unit-1".equals(unitKey)) {
                return Map.of();
            }
            return Map.of(
                    "act-a", new Completions("choice", 2, 2, 150, 1, 0, 0),
                    "speak", new Completions("speech", 3, 1, 100, 0, 1, 2));
        }

        @Override
        public Map<String, Start> lastStarts(Collection<String> metricsIds) {
            return Map.of(
                    "S1", new Start("unit-1", "act-a", NOW.minus(Duration.ofDays(8))),
                    "S2", new Start("unit-1", "act-a", NOW.minus(Duration.ofDays(6))),
                    "S3", new Start("unit-2", "other", NOW.minus(Duration.ofDays(30))));
        }

        @Override
        public Map<String, Map<String, Instant>> lastCompletions(
                String unitKey, Collection<String> metricsIds) {
            this.completionRequests.add(List.copyOf(metricsIds));
            return Map.of();
        }
    }

    private String token(String email, Role role) {
        boolean student = role == Role.STUDENT;
        String id =
                this.users
                        .insert(
                                new User(
                                        null,
                                        email,
                                        this.passwords.hash("senha123"),
                                        student ? LocalDate.of(1995, 5, 20) : null,
                                        role,
                                        AccountStatus.ACTIVE,
                                        student ? UUID.randomUUID() : null,
                                        "Nome",
                                        null,
                                        student ? "0.1" : null,
                                        student ? "0.2" : null,
                                        student ? NOW : null,
                                        NOW,
                                        NOW,
                                        null,
                                        null))
                        .orElseThrow();
        return this.sessions.create(id, role).token();
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token)
            throws Exception {
        return this.mvc.perform(
                request.cookie(new Cookie("fluveny_session", token))
                        .header("X-Fluveny-Client", "web"));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void anonymousIs401() throws Exception {
        expectProblem(
                this.mvc.perform(
                        get(CONTENT).param("unitKey", "unit-1").header("X-Fluveny-Client", "web")),
                401,
                "UNAUTHENTICATED");
        assertThat(this.queries.units).isEmpty();
    }

    @Test
    void aStudentIs403() throws Exception {
        String token = token("aluno@example.com", Role.STUDENT);
        expectProblem(
                perform(get(CONTENT).param("unitKey", "unit-1"), token), 403, "ACCESS_DENIED");
        assertThat(this.queries.units).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTENT_CREATOR", "ADMIN"})
    void contentCreatorAndAdminGetTheColumns(String role) throws Exception {
        String token = token("equipe@example.com", Role.valueOf(role));
        perform(get(CONTENT).param("unitKey", "unit-1"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.activities.length()").value(3))
                .andExpect(jsonPath("$.data.activities[0].activityKey").value("act-a"))
                .andExpect(jsonPath("$.data.activities[0].activityType").value("choice"))
                .andExpect(jsonPath("$.data.activities[0].started").value(2))
                .andExpect(jsonPath("$.data.activities[0].firstCompletions").value(2))
                .andExpect(jsonPath("$.data.activities[0].averageResultPct").value(75.0))
                .andExpect(jsonPath("$.data.activities[0].firstAttemptErrorPct").value(50.0))
                .andExpect(jsonPath("$.data.activities[0].abandonmentPct").value(50.0))
                .andExpect(jsonPath("$.data.activities[0].extraHelpPct").value(0.0))
                .andExpect(jsonPath("$.data.activities[0].cantSpeakPct").isEmpty())
                .andExpect(jsonPath("$.data.activities[1].activityKey").value("speak"))
                .andExpect(jsonPath("$.data.activities[1].averageResultPct").value(100.0))
                .andExpect(jsonPath("$.data.activities[1].firstAttemptErrorPct").value(0.0))
                .andExpect(jsonPath("$.data.activities[1].abandonmentPct").value(0.0))
                .andExpect(jsonPath("$.data.activities[1].extraHelpPct").value(33.3))
                .andExpect(jsonPath("$.data.activities[1].cantSpeakPct").value(66.7))
                .andExpect(jsonPath("$.data.activities[2].activityKey").value("visitor-only"))
                .andExpect(jsonPath("$.data.activities[2].activityType").isEmpty())
                .andExpect(jsonPath("$.data.activities[2].started").value(0))
                .andExpect(jsonPath("$.data.activities[2].averageResultPct").isEmpty())
                .andExpect(jsonPath("$.data.activities[2].abandonmentPct").isEmpty());
        // Só S1 (o último início é desta Unidade, há 8 dias) é candidato ao abandono.
        assertThat(this.queries.completionRequests)
                .singleElement()
                .satisfies(ids -> {
                    assertThat(ids).containsExactly("S1");
                });
    }

    @Test
    void aUnitWithoutEventsIsAnEmptyList() throws Exception {
        String token = token("letras@example.com", Role.CONTENT_CREATOR);
        perform(get(CONTENT).param("unitKey", "unit-9"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitKey").value("unit-9"))
                .andExpect(jsonPath("$.data.activities").isEmpty());
    }

    @Test
    void aMissingOrBlankUnitKeyIs400() throws Exception {
        String token = token("letras@example.com", Role.CONTENT_CREATOR);
        expectProblem(perform(get(CONTENT), token), 400, "VALIDATION_FAILED");
        expectProblem(perform(get(CONTENT).param("unitKey", ""), token), 400, "VALIDATION_FAILED");
        expectProblem(
                perform(get(CONTENT).param("unitKey", "  "), token), 400, "VALIDATION_FAILED");
        assertThat(this.queries.units).isEmpty();
    }
}
