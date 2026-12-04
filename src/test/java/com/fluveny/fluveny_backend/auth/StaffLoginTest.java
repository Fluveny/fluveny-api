package com.fluveny.fluveny_backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.TestAppUrl;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.Passwords;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.infrastructure.Session;
import com.fluveny.fluveny_backend.auth.infrastructure.ThrottleEntry;
import com.fluveny.fluveny_backend.mail.infrastructure.OutboxMail;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrada da equipe (história 4.2): o login do Painel, a recusa da equipe no login do Aluno, a
 * sessão de 12 horas sem renovação, o "quem sou eu" e o link de redefinição da equipe. Uma linha da
 * matriz por teste, sem Mongo ({@link InMemoryAccounts}), com um relógio que o teste controla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, StaffLoginTest.Config.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class StaffLoginTest {

    private static final String STAFF_LOGIN = "/api/v1/auth/staff/login";

    private static final String LOGIN = "/api/v1/auth/login";

    private static final String LOGOUT = "/api/v1/auth/logout";

    private static final String RECOVERY = "/api/v1/auth/password-recovery";

    private static final String RESET = "/api/v1/auth/password-reset";

    private static final String STAFF_ME = "/api/v1/staff/me";

    private static final String PASSWORD = "senha123";

    private static final Instant BASE = Instant.parse("2026-12-04T15:00:00Z");

    private static final Pattern STAFF_LINK =
            Pattern.compile(
                    Pattern.quote(TestAppUrl.URL + "/definir-senha?token=")
                            + "([A-Za-z0-9_-]{43})"
                            + Pattern.quote("&tipo=redefinicao")
                            + "\\n");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final AtomicInteger RUNS = new AtomicInteger();

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Passwords passwords;

    @Autowired private MutableClock clock;

    /** O início deste teste: um dia novo, com as janelas dos limites da recuperação zeradas. */
    private Instant now;

    /** A origem deste teste. */
    private String ip;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        int run = RUNS.incrementAndGet();
        this.now = BASE.plus(Duration.ofDays(run));
        this.clock.set(this.now);
        this.ip = "203.0." + (113 + run / 250) + "." + (1 + run % 250);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(BASE);
        }

        @Bean
        @Primary
        PasswordRecoveryExecutor synchronousRecoveryExecutor() {
            return new PasswordRecoveryExecutor(Runnable::run);
        }
    }

    private String account(String email, Role role, AccountStatus status) {
        boolean student = role == Role.STUDENT;
        return this.users
                .insert(
                        new User(
                                null,
                                email,
                                this.passwords.hash(PASSWORD),
                                student ? LocalDate.of(1995, 5, 20) : null,
                                role,
                                status,
                                student ? UUID.randomUUID() : null,
                                "Ana",
                                null,
                                student ? "0.1" : null,
                                student ? "0.2" : null,
                                student ? this.now : null,
                                this.now,
                                this.now,
                                null,
                                null))
                .orElseThrow();
    }

    private ResultActions login(String path, String email, String password, String client)
            throws Exception {
        return this.mvc.perform(
                post(path)
                        .header("X-Fluveny-Client", client)
                        .header("X-Fluveny-Client-IP", this.ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                MAPPER.createObjectNode()
                                        .put("email", email)
                                        .put("password", password)
                                        .toString()));
    }

    private ResultActions staffLogin(String email, String password) throws Exception {
        return login(STAFF_LOGIN, email, password, "web");
    }

    private String staffCookie(String email) throws Exception {
        String setCookie =
                staffLogin(email, PASSWORD)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.SET_COOKIE);
        return setCookie.substring("fluveny_session=".length(), setCookie.indexOf(';'));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    private ThrottleEntry entryFor(String kind, String value) {
        return this.accounts.throttle.get(
                OpaqueTokens.hash("fluveny-login-throttle\n" + kind + "\n" + value));
    }

    // Entrar no Painel.

    @Test
    void anAdminEntersWithATwelveHourCookieAndSession() throws Exception {
        String userId = account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String setCookie =
                staffLogin("admin@example.com", PASSWORD)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.staff.name").value("Ana"))
                        .andExpect(jsonPath("$.data.staff.email").value("admin@example.com"))
                        .andExpect(jsonPath("$.data.staff.role").value("ADMIN"))
                        .andExpect(jsonPath("$.data.student").doesNotExist())
                        .andExpect(jsonPath("$.data.sessionToken").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .matches("fluveny_session=[A-Za-z0-9_-]{43};.*")
                .contains("Path=/api")
                .contains("Max-Age=43200")
                .contains("Secure")
                .contains("HttpOnly")
                .contains("SameSite=Lax");
        assertThat(this.accounts.sessions).hasSize(1);
        Session session = this.accounts.sessions.values().iterator().next();
        assertThat(session.userId()).isEqualTo(userId);
        assertThat(session.role()).isEqualTo(Role.ADMIN);
        assertThat(session.expiresAt()).isEqualTo(this.now.plus(Duration.ofHours(12)));
        String token = setCookie.substring("fluveny_session=".length(), setCookie.indexOf(';'));
        this.mvc
                .perform(get(STAFF_ME).cookie(new Cookie("fluveny_session", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andExpect(jsonPath("$.data.email").value("admin@example.com"));
    }

    @Test
    void aContentCreatorEntersToo() throws Exception {
        account("criador@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        staffLogin("criador@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.staff.role").value("CONTENT_CREATOR"));
    }

    @Test
    void onAndroidTheTokenGoesOnlyInTheBody() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String response =
                login(STAFF_LOGIN, "admin@example.com", PASSWORD, "android")
                        .andExpect(status().isOk())
                        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String token = MAPPER.readTree(response).path("data").path("sessionToken").asString();
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        this.mvc
                .perform(get(STAFF_ME).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void aStudentWithTheRightPasswordGetsTheGeneric401AndItCountsAsAFailure() throws Exception {
        account("ana@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        String student =
                expectProblem(staffLogin("ana@example.com", PASSWORD), 401, "INVALID_CREDENTIALS")
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String unknown =
                expectProblem(
                                staffLogin("ninguem@example.com", PASSWORD),
                                401,
                                "INVALID_CREDENTIALS")
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(MAPPER.readTree(student).path("detail"))
                .isEqualTo(MAPPER.readTree(unknown).path("detail"));
        assertThat(this.accounts.sessions).isEmpty();
        assertThat(entryFor("account", "ana@example.com").failures()).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(
            value = Role.class,
            names = {"ADMIN", "CONTENT_CREATOR"})
    void theStaffGetsTheGeneric401InTheStudentLoginAndItCountsAsAFailure(Role role)
            throws Exception {
        account("equipe@example.com", role, AccountStatus.ACTIVE);
        expectProblem(
                login(LOGIN, "equipe@example.com", PASSWORD, "web"), 401, "INVALID_CREDENTIALS");
        assertThat(this.accounts.sessions).isEmpty();
        assertThat(entryFor("account", "equipe@example.com").failures()).isEqualTo(1);
    }

    @Test
    void aWrongPasswordIsTheGeneric401() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        expectProblem(staffLogin("admin@example.com", "errada123"), 401, "INVALID_CREDENTIALS")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        assertThat(this.accounts.sessions).isEmpty();
    }

    @Test
    void aDeactivatedStaffWithTheRightPasswordIs403() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.DEACTIVATED);
        expectProblem(staffLogin("admin@example.com", "errada123"), 401, "INVALID_CREDENTIALS");
        expectProblem(staffLogin("admin@example.com", PASSWORD), 403, "ACCOUNT_DEACTIVATED");
        assertThat(this.accounts.sessions).isEmpty();
    }

    /** Desativado do outro público: nem o 403 revela a conta. */
    @Test
    void aDeactivatedStudentInThePanelIsTheGeneric401() throws Exception {
        account("ana@example.com", Role.STUDENT, AccountStatus.DEACTIVATED);
        expectProblem(staffLogin("ana@example.com", PASSWORD), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void anInvitedStaffIsTheGeneric401() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.INVITED);
        expectProblem(staffLogin("admin@example.com", PASSWORD), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void withoutTheClientHeaderIs400() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        expectProblem(
                this.mvc.perform(
                        post(STAFF_LOGIN)
                                .header("X-Fluveny-Client-IP", this.ip)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"admin@example.com\",\"password\":\"senha123\"}")),
                400,
                "CLIENT_HEADER_REQUIRED");
    }

    @Test
    void theSameProgressiveDelayApplies() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        for (int i = 0; i < 3; i++) {
            expectProblem(staffLogin("admin@example.com", "errada123"), 401, "INVALID_CREDENTIALS");
        }
        expectProblem(staffLogin("admin@example.com", PASSWORD), 429, "LOGIN_THROTTLED")
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"));
        this.clock.advance(Duration.ofSeconds(1));
        staffLogin("admin@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void aStaffLoginRevokesTheStudentSessionOfTheSameBrowser() throws Exception {
        account("ana@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String setCookie =
                login(LOGIN, "ana@example.com", PASSWORD, "web")
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.SET_COOKIE);
        String old = setCookie.substring("fluveny_session=".length(), setCookie.indexOf(';'));
        this.mvc
                .perform(
                        post(STAFF_LOGIN)
                                .cookie(new Cookie("fluveny_session", old))
                                .header("X-Fluveny-Client", "web")
                                .header("X-Fluveny-Client-IP", this.ip)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"admin@example.com\",\"password\":\""
                                                + PASSWORD
                                                + "\"}"))
                .andExpect(status().isOk());
        assertThat(this.accounts.sessions).hasSize(1).doesNotContainKey(OpaqueTokens.hash(old));
    }

    // A sessão.

    @Test
    void theStaffSessionDoesNotSlideAndEndsAfterTwelveHours() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        Cookie cookie = new Cookie("fluveny_session", staffCookie("admin@example.com"));
        this.clock.advance(Duration.ofHours(11).plusMinutes(59));
        this.mvc
                .perform(get(STAFF_ME).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(this.accounts.sessions.values().iterator().next().expiresAt())
                .isEqualTo(this.now.plus(Duration.ofHours(12)));
        this.clock.advance(Duration.ofMinutes(1));
        expectProblem(this.mvc.perform(get(STAFF_ME).cookie(cookie)), 401, "UNAUTHENTICATED");
    }

    @Test
    void withoutASessionTheStaffProfileIs401() throws Exception {
        expectProblem(this.mvc.perform(get(STAFF_ME)), 401, "UNAUTHENTICATED")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
    }

    @Test
    void theLogoutEndsTheStaffSession() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        Cookie cookie = new Cookie("fluveny_session", staffCookie("admin@example.com"));
        this.mvc
                .perform(post(LOGOUT).cookie(cookie).header("X-Fluveny-Client", "web"))
                .andExpect(status().isNoContent())
                .andExpect(
                        header().string(
                                        HttpHeaders.SET_COOKIE,
                                        org.hamcrest.Matchers.containsString("Max-Age=0")));
        assertThat(this.accounts.sessions).isEmpty();
        expectProblem(this.mvc.perform(get(STAFF_ME).cookie(cookie)), 401, "UNAUTHENTICATED");
    }

    // Esqueci a senha.

    private ResultActions recover(String email) throws Exception {
        return this.mvc.perform(
                post(RECOVERY)
                        .header("X-Fluveny-Client-IP", this.ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.createObjectNode().put("email", email).toString()));
    }

    @Test
    void theStaffGetsTheDefinirSenhaLinkAndTheResetRevokesTheSessions() throws Exception {
        account("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        Cookie cookie = new Cookie("fluveny_session", staffCookie("admin@example.com"));

        recover("admin@example.com").andExpect(status().isAccepted());

        assertThat(this.accounts.outbox.all()).hasSize(1);
        OutboxMail mail = this.accounts.outbox.all().getFirst();
        assertThat(mail.subject()).isEqualTo("Reset your Fluveny password");
        assertThat(mail.text())
                .contains("The link works for 1 hour and only once.")
                .doesNotContain("/redefinir-senha");
        Matcher matcher = STAFF_LINK.matcher(mail.text());
        assertThat(matcher.find()).as("link da equipe no e-mail").isTrue();

        this.mvc
                .perform(
                        post(RESET)
                                .header("X-Fluveny-Client-IP", this.ip)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", matcher.group(1))
                                                .put("password", "novaSenha9")
                                                .toString()))
                .andExpect(status().isNoContent());
        assertThat(this.accounts.sessions).isEmpty();
        expectProblem(this.mvc.perform(get(STAFF_ME).cookie(cookie)), 401, "UNAUTHENTICATED");
        staffLogin("admin@example.com", "novaSenha9").andExpect(status().isOk());
    }

    @Test
    void theStudentKeepsTheRedefinirSenhaLink() throws Exception {
        account("ana@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        recover("ana@example.com").andExpect(status().isAccepted());
        assertThat(this.accounts.outbox.all().getFirst().text())
                .contains(TestAppUrl.URL + "/redefinir-senha?token=")
                .doesNotContain("tipo=redefinicao");
    }

    @Test
    void anUnknownEmailSendsNothing() throws Exception {
        recover("ninguem@example.com").andExpect(status().isAccepted());
        assertThat(this.accounts.outbox.all()).isEmpty();
    }
}
