package com.fluveny.fluveny_backend.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.nio.charset.StandardCharsets;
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
 * As rotas dos indicadores de uso (história 5.1), sem Mongo: a matriz de autorização (anônimo 401,
 * {@code STUDENT} e {@code CONTENT_CREATOR} 403, {@code ADMIN} ok), o período em dias de São Paulo
 * (o intervalo que chega às consultas), os 400 do período e os cabeçalhos da planilha. Os números
 * ficam no {@link UsageIndicatorsMongoIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, UsageIndicatorsRoutesTest.Config.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class UsageIndicatorsRoutesTest {

    private static final String USAGE = "/api/v1/metrics/usage";

    private static final String EXPORT = USAGE + "/export";

    /** 05/12/2026, 12:00 em São Paulo. */
    private static final Instant NOW = Instant.parse("2026-12-05T15:00:00Z");

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Passwords passwords;

    @Autowired private Sessions sessions;

    @Autowired private FixedQueries queries;

    private String adminToken;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.queries.ranges.clear();
        this.adminToken = token("admin@example.com", Role.ADMIN);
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

    /** Consultas com números fixos, que guardam os intervalos pedidos. */
    static class FixedQueries implements EventQueries {

        final List<Instant[]> ranges = new ArrayList<>();

        @Override
        public long count(EventType type, Instant from, Instant to, Map<String, Object> equals) {
            this.ranges.add(new Instant[] {from, to});
            return (type == EventType.STUDENT_REGISTERED && equals.isEmpty()) ? 7 : 1;
        }

        @Override
        public long countHaving(EventType type, Instant from, Instant to, String field) {
            return 2;
        }

        @Override
        public long countDistinct(EventType type, Instant from, Instant to, String field) {
            return 3;
        }

        @Override
        public DaysPerStudent daysPerStudent(
                EventType type, Instant from, Instant to, ZoneId zone) {
            return new DaysPerStudent(2, 3);
        }

        @Override
        public List<Occurrence> registrations(Instant from, Instant to) {
            return List.of(new Occurrence(UUID.randomUUID().toString(), from));
        }

        @Override
        public Map<String, List<Instant>> occurrences(
                EventType type, Collection<String> metricsIds, Instant from, Instant to) {
            return Map.of();
        }

        @Override
        public Map<Integer, Long> histogram(
                EventType type, Instant from, Instant to, String field) {
            return Map.of(4, 1L, 2, 1L);
        }

        @Override
        public Map<String, Set<String>> startersByActivity(String unitKey) {
            return Map.of();
        }

        @Override
        public Map<String, Completions> completionsByActivity(String unitKey) {
            return Map.of();
        }

        @Override
        public Map<String, Start> lastStarts(Collection<String> metricsIds) {
            return Map.of();
        }

        @Override
        public Map<String, Map<String, Instant>> lastCompletions(
                String unitKey, Collection<String> metricsIds) {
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

    private static List<MockHttpServletRequestBuilder> routes() {
        return List.of(
                get(USAGE).param("from", "2026-11-01").param("to", "2026-11-30"),
                get(EXPORT).param("from", "2026-11-01").param("to", "2026-11-30"));
    }

    @Test
    void anonymousIs401OnBothRoutes() throws Exception {
        for (MockHttpServletRequestBuilder route : routes()) {
            expectProblem(
                    this.mvc.perform(route.header("X-Fluveny-Client", "web")),
                    401,
                    "UNAUTHENTICATED");
        }
        assertThat(this.queries.ranges).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "CONTENT_CREATOR"})
    void otherRolesAre403OnBothRoutes(String role) throws Exception {
        String token = token("quem@example.com", Role.valueOf(role));
        for (MockHttpServletRequestBuilder route : routes()) {
            expectProblem(perform(route, token), 403, "ACCESS_DENIED");
        }
        assertThat(this.queries.ranges).isEmpty();
    }

    @Test
    void anAdminGetsTheIndicatorsOfThePeriodInSaoPauloDays() throws Exception {
        perform(routes().getFirst(), this.adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-11-01"))
                .andExpect(jsonPath("$.data.to").value("2026-11-30"))
                .andExpect(jsonPath("$.data.activeFrom").value("2026-11-24"))
                .andExpect(jsonPath("$.data.registrations.students").value(7))
                .andExpect(jsonPath("$.data.successMetrics.sm3Registrations").value(7))
                .andExpect(jsonPath("$.data.successMetrics.sm1UnitWithin30DaysPct").value(0.0))
                .andExpect(jsonPath("$.data.successMetrics.sm2VisitorConversionPct").value(33.3))
                .andExpect(jsonPath("$.data.successMetrics.sm5SpeechAnsweredPct").value(50.0))
                .andExpect(jsonPath("$.data.successMetrics.sm6ConfidencePct").value(50.0))
                .andExpect(jsonPath("$.data.progress.averageActivityDays").value(1.5))
                .andExpect(jsonPath("$.data.survey.averageConfidence").value(3.0))
                .andExpect(jsonPath("$.data.survey.confidence[1].score").value(2))
                .andExpect(jsonPath("$.data.survey.confidence[1].count").value(1));
        // [01/11 00:00, 01/12 00:00) em São Paulo (UTC-3).
        assertThat(this.queries.ranges)
                .first()
                .satisfies(range -> {
                    assertThat(range[0]).isEqualTo(Instant.parse("2026-11-01T03:00:00Z"));
                    assertThat(range[1]).isEqualTo(Instant.parse("2026-12-01T03:00:00Z"));
                });
    }

    @Test
    void anAdminExportsTheSpreadsheet() throws Exception {
        byte[] body =
                perform(routes().getLast(), this.adminToken)
                        .andExpect(status().isOk())
                        .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                        .andExpect(
                                header().string(
                                                "Content-Disposition",
                                                "attachment;"
                                                        + " filename=\"indicadores-de-uso-2026-11-01-a-2026-11-30.csv\""))
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();
        String csv = new String(body, StandardCharsets.UTF_8);
        assertThat(csv)
                .startsWith("﻿Período;01/11/2026 a 30/11/2026\r\n")
                .contains(UsageLabels.SM2 + ";33,3\r\n", UsageLabels.STUDENTS + ";7\r\n");
    }

    @Test
    void todayIsAcceptedAndTomorrowIs400() throws Exception {
        perform(get(USAGE).param("from", "2026-12-05").param("to", "2026-12-05"), this.adminToken)
                .andExpect(status().isOk());
        expectProblem(
                        perform(
                                get(USAGE).param("from", "2026-12-05").param("to", "2026-12-06"),
                                this.adminToken),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("to"));
    }

    @Test
    void anInvalidPeriodIs400OnBothRoutes() throws Exception {
        String[][] periods = {
            {"2026-11-30", "2026-11-01"},
            {"2025-11-01", "2026-11-02"},
            {"2026-11-31", "2026-12-01"},
            {"01/11/2026", "2026-11-30"},
            {"2026-11-01", null}
        };
        for (String path : List.of(USAGE, EXPORT)) {
            for (String[] period : periods) {
                MockHttpServletRequestBuilder request = get(path).param("from", period[0]);
                if (period[1] != null) {
                    request.param("to", period[1]);
                }
                expectProblem(perform(request, this.adminToken), 400, "VALIDATION_FAILED");
            }
        }
        assertThat(this.queries.ranges).isEmpty();
        // 366 dias ainda valem.
        perform(get(USAGE).param("from", "2025-11-01").param("to", "2026-11-01"), this.adminToken)
                .andExpect(status().isOk());
    }
}
