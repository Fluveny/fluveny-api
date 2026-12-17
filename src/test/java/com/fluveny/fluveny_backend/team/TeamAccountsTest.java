package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.TestAppUrl;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.Passwords;
import com.fluveny.fluveny_backend.account.infrastructure.OneTimeToken;
import com.fluveny.fluveny_backend.account.infrastructure.OneTimeTokenStore;
import com.fluveny.fluveny_backend.account.infrastructure.TokenPurpose;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.MutableClock;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.auth.infrastructure.Session;
import com.fluveny.fluveny_backend.mail.MailPriority;
import com.fluveny.fluveny_backend.mail.infrastructure.OutboxMail;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Contas da equipe (história 4.3, FR-32, AD-13): a matriz de I/O e a de autorização das rotas de
 * {@code team}, sem Mongo ({@link InMemoryAccounts}), com um relógio que o teste controla. A
 * corrida dos dois últimos Administradores fica no {@link TeamAccountsIT}, contra o Mongo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, TeamAccountsTest.Config.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class TeamAccountsTest {

    private static final String ACCOUNTS = "/api/v1/team/accounts";

    private static final String STAFF_LOGIN = "/api/v1/auth/staff/login";

    private static final String STAFF_ME = "/api/v1/staff/me";

    private static final String SETUP = "/api/v1/auth/password-setup";

    private static final String RESET = "/api/v1/auth/password-reset";

    private static final String PASSWORD = "senha123";

    private static final Instant BASE = Instant.parse("2026-12-04T15:00:00Z");

    private static final Pattern LINK =
            Pattern.compile(
                    Pattern.quote(TestAppUrl.URL + "/definir-senha?token=")
                            + "([A-Za-z0-9_-]{43})\\n");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final AtomicInteger RUNS = new AtomicInteger();

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Passwords passwords;

    @Autowired private Sessions sessions;

    @Autowired private MutableClock clock;

    @Autowired private TeamAccounts team;

    @Autowired private OneTimeTokenStore tokenStore;

    private Instant now;

    /** A origem deste teste (o limite do login é por origem). */
    private String ip;

    /** O Administrador que chama as rotas. */
    private String adminId;

    private String adminToken;

    @BeforeEach
    void reset() {
        this.accounts.clear();
        int run = RUNS.incrementAndGet();
        this.now = BASE.plus(Duration.ofDays(run));
        this.clock.set(this.now);
        this.ip = "198.51." + (100 + run / 250) + "." + (1 + run % 250);
        this.adminId = account("admin@example.com", "Bia", Role.ADMIN, AccountStatus.ACTIVE);
        this.adminToken = this.sessions.create(this.adminId, Role.ADMIN).token();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(BASE);
        }
    }

    private String account(String email, String name, Role role, AccountStatus status) {
        return account(email, name, role, status, this.passwords.hash(PASSWORD));
    }

    private String account(
            String email, String name, Role role, AccountStatus status, String passwordHash) {
        boolean student = role == Role.STUDENT;
        return this.users
                .insert(
                        new User(
                                null,
                                email,
                                passwordHash,
                                student ? LocalDate.of(1995, 5, 20) : null,
                                role,
                                status,
                                student ? UUID.randomUUID() : null,
                                name,
                                null,
                                student ? "0.1" : null,
                                student ? "0.2" : null,
                                student ? this.now : null,
                                this.now,
                                (passwordHash == null) ? null : this.now,
                                null,
                                null))
                .orElseThrow();
    }

    private User user(String id) {
        return this.users.findById(id).orElseThrow();
    }

    private static MockHttpServletRequestBuilder asCookie(
            MockHttpServletRequestBuilder request, String token) {
        return request.cookie(new Cookie("fluveny_session", token))
                .header("X-Fluveny-Client", "web");
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token)
            throws Exception {
        return this.mvc.perform(asCookie(request, token));
    }

    private ResultActions create(String token, ObjectNode body) throws Exception {
        return perform(
                post(ACCOUNTS).contentType(MediaType.APPLICATION_JSON).content(body.toString()),
                token);
    }

    private static ObjectNode body(String name, String email, String role) {
        return MAPPER.createObjectNode().put("name", name).put("email", email).put("role", role);
    }

    private ResultActions deactivate(String token, String id) throws Exception {
        return perform(post(ACCOUNTS + "/" + id + "/deactivate"), token);
    }

    private ResultActions reactivate(String token, String id) throws Exception {
        return perform(post(ACCOUNTS + "/" + id + "/reactivate"), token);
    }

    private ResultActions staffLogin(String email) throws Exception {
        return this.mvc.perform(
                post(STAFF_LOGIN)
                        .header("X-Fluveny-Client", "web")
                        .header("X-Fluveny-Client-IP", this.ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                MAPPER.createObjectNode()
                                        .put("email", email)
                                        .put("password", PASSWORD)
                                        .toString()));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }

    private List<OutboxMail> mailsTo(String email) {
        return this.accounts.outbox.all().stream().filter(mail -> mail.to().equals(email)).toList();
    }

    private static String token(OutboxMail mail) {
        Matcher matcher = LINK.matcher(mail.text());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private List<Session> sessionsOf(String userId) {
        return this.accounts.sessions.values().stream()
                .filter(session -> session.userId().equals(userId))
                .toList();
    }

    // Listar.

    @Test
    void theListHasTheTeamInAnyStatusByNameThenEmailAndNoStudents() throws Exception {
        account("zeca@example.com", "carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        account("ana@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.DEACTIVATED);
        account("novo@example.com", "Davi", Role.ADMIN, AccountStatus.INVITED, null);
        account("aluno@example.com", "Aaron", Role.STUDENT, AccountStatus.ACTIVE);
        account("semnome@example.com", null, Role.ADMIN, AccountStatus.INVITED, null);

        perform(get(ACCOUNTS), this.adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].name").value("Bia"))
                .andExpect(jsonPath("$.data[0].id").value(this.adminId))
                .andExpect(jsonPath("$.data[0].email").value("admin@example.com"))
                .andExpect(jsonPath("$.data[0].role").value("ADMIN"))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[1].email").value("ana@example.com"))
                .andExpect(jsonPath("$.data[1].status").value("DEACTIVATED"))
                .andExpect(jsonPath("$.data[2].email").value("zeca@example.com"))
                .andExpect(jsonPath("$.data[2].role").value("CONTENT_CREATOR"))
                .andExpect(jsonPath("$.data[3].name").value("Davi"))
                .andExpect(jsonPath("$.data[3].status").value("INVITED"))
                .andExpect(jsonPath("$.data[4].email").value("semnome@example.com"))
                .andExpect(jsonPath("$.data[4].name").doesNotExist())
                .andExpect(jsonPath("$.data[*].passwordHash").doesNotExist());
    }

    /** A ordem do português: acento e caixa não pesam ("Ângela" antes de "Bruno"). */
    @Test
    void theListFollowsThePortugueseOrderIgnoringAccentsAndCase() throws Exception {
        account("bruno@example.com", "Bruno", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        account("angela@example.com", "Ângela", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        account("erica@example.com", "érica", Role.ADMIN, AccountStatus.INVITED, null);

        perform(get(ACCOUNTS), this.adminToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("Ângela"))
                .andExpect(jsonPath("$.data[1].name").value("Bia"))
                .andExpect(jsonPath("$.data[2].name").value("Bruno"))
                .andExpect(jsonPath("$.data[3].name").value("érica"));
    }

    // Criar.

    @Test
    void aNewCreatorIsInvitedWithOneSetupLink() throws Exception {
        create(this.adminToken, body("  Carla  ", "Carla@Example.com", "CONTENT_CREATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isString())
                .andExpect(jsonPath("$.data.name").value("Carla"))
                .andExpect(jsonPath("$.data.email").value("carla@example.com"))
                .andExpect(jsonPath("$.data.role").value("CONTENT_CREATOR"))
                .andExpect(jsonPath("$.data.status").value("INVITED"));

        User created = this.users.findByEmail("carla@example.com").orElseThrow();
        assertThat(created.status()).isEqualTo(AccountStatus.INVITED);
        assertThat(created.role()).isEqualTo(Role.CONTENT_CREATOR);
        assertThat(created.passwordHash()).isNull();
        List<OutboxMail> mails = mailsTo("carla@example.com");
        assertThat(mails).hasSize(1);
        assertThat(mails.getFirst().priority()).isEqualTo(MailPriority.HIGH);
        assertThat(mails.getFirst().text()).startsWith("Hi, Carla!");
        token(mails.getFirst());

        // O link da 4.1 ativa a conta, que entra no Painel.
        this.mvc
                .perform(
                        post(SETUP)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", token(mails.getFirst()))
                                                .put("password", PASSWORD)
                                                .toString()))
                .andExpect(status().isNoContent());
        staffLogin("carla@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.staff.role").value("CONTENT_CREATOR"));
    }

    @Test
    void anAdminCanBeCreatedToo() throws Exception {
        create(this.adminToken, body("Davi", "davi@example.com", "ADMIN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("ADMIN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"aluno@example.com", "ADMIN@example.com"})
    void anEmailOfAnyAccountIsTakenAndNothingIsCreated(String email) throws Exception {
        account("aluno@example.com", "Aaron", Role.STUDENT, AccountStatus.ACTIVE);
        int before = this.accounts.users.size();
        expectProblem(
                create(this.adminToken, body("Carla", email, "CONTENT_CREATOR")),
                409,
                "EMAIL_TAKEN");
        assertThat(this.accounts.users).hasSize(before);
        assertThat(this.accounts.outbox.all()).isEmpty();
        assertThat(this.accounts.tokens).isEmpty();
    }

    static Stream<Arguments> invalidBodies() {
        return Stream.of(
                Arguments.of(body("", "c@example.com", "ADMIN")),
                Arguments.of(body("   ", "c@example.com", "ADMIN")),
                Arguments.of(body("x".repeat(61), "c@example.com", "ADMIN")),
                Arguments.of(body("Carla", "não-é-email", "ADMIN")),
                Arguments.of(body("Carla", "c@example.com", "STUDENT")),
                Arguments.of(body("Carla", "c@example.com", "DEPLOY")),
                Arguments.of(
                        MAPPER.createObjectNode().put("name", "Carla").put("email", "c@e.com")),
                Arguments.of(body("Carla", "c@example.com", "ADMIN").put("password", "senha123")));
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void anInvalidBodyIs400AndNothingIsCreated(ObjectNode invalid) throws Exception {
        expectProblem(create(this.adminToken, invalid), 400, "VALIDATION_FAILED");
        assertThat(this.accounts.users).hasSize(1);
        assertThat(this.accounts.outbox.all()).isEmpty();
    }

    @Test
    void aNameOfSixtyCharactersIsAccepted() throws Exception {
        create(this.adminToken, body("x".repeat(60), "c@example.com", "ADMIN"))
                .andExpect(status().isCreated());
    }

    /** O limite vale depois de aparar: 60 com espaços nas pontas passa; 61 de verdade, não. */
    @Test
    void theNameLimitCountsAfterStrippingTheEdges() throws Exception {
        create(this.adminToken, body("  " + "x".repeat(60) + " ", "c@example.com", "ADMIN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("x".repeat(60)));
        expectProblem(
                        create(
                                this.adminToken,
                                body(" " + "y".repeat(61) + " ", "d@example.com", "ADMIN")),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        assertThat(this.users.findByEmail("d@example.com")).isEmpty();
    }

    // Desativar.

    @Test
    void deactivatingACreatorEndsAllItsSessionsAndTheNextRequestSaysDeactivated() throws Exception {
        String creatorId =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String cookie = this.sessions.create(creatorId, Role.CONTENT_CREATOR).token();
        String bearer = this.sessions.create(creatorId, Role.CONTENT_CREATOR).token();
        perform(get(STAFF_ME), cookie).andExpect(status().isOk());

        deactivate(this.adminToken, creatorId).andExpect(status().isNoContent());

        assertThat(user(creatorId).status()).isEqualTo(AccountStatus.DEACTIVATED);
        assertThat(sessionsOf(creatorId)).hasSize(2).allMatch(s -> s.revokedAt() != null);
        expectProblem(perform(get(STAFF_ME), cookie), 401, "ACCOUNT_DEACTIVATED")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        expectProblem(
                this.mvc.perform(get(STAFF_ME).header("Authorization", "Bearer " + bearer)),
                401,
                "ACCOUNT_DEACTIVATED");
        // A sessão encerrada não serve para nada, nem para escrever.
        expectProblem(deactivate(cookie, this.adminId), 401, "ACCOUNT_DEACTIVATED");
        assertThat(user(this.adminId).status()).isEqualTo(AccountStatus.ACTIVE);
        expectProblem(staffLogin("carla@example.com"), 403, "ACCOUNT_DEACTIVATED");
        // As sessões do Administrador seguem.
        perform(get(ACCOUNTS), this.adminToken).andExpect(status().isOk());
    }

    @Test
    void deactivatingAnInvitedAccountDeletesItsSetupLinks() throws Exception {
        create(this.adminToken, body("Carla", "carla@example.com", "CONTENT_CREATOR"))
                .andExpect(status().isCreated());
        String id = this.users.findByEmail("carla@example.com").orElseThrow().id();
        String link = token(mailsTo("carla@example.com").getFirst());

        deactivate(this.adminToken, id).andExpect(status().isNoContent());

        assertThat(user(id).status()).isEqualTo(AccountStatus.DEACTIVATED);
        assertThat(this.accounts.tokens.values())
                .noneMatch(t -> t.userId().equals(id) && t.purpose() == TokenPurpose.ACCOUNT_SETUP);
        expectProblem(
                this.mvc.perform(
                        post(SETUP)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", link)
                                                .put("password", PASSWORD)
                                                .toString())),
                410,
                "ACCOUNT_SETUP_LINK_INVALID");
    }

    @Test
    void theAdminCannotDeactivateTheirOwnAccount() throws Exception {
        account("outro@example.com", "Outro", Role.ADMIN, AccountStatus.ACTIVE);
        expectProblem(deactivate(this.adminToken, this.adminId), 409, "SELF_DEACTIVATION");
        // O mesmo id em hex maiúsculo é a mesma conta.
        expectProblem(
                deactivate(this.adminToken, this.adminId.toUpperCase(java.util.Locale.ROOT)),
                409,
                "SELF_DEACTIVATION");
        assertThat(user(this.adminId).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    /** O autor que deixou de ser ADMIN ACTIVE no meio: 401 ACCOUNT_DEACTIVATED, e nada muda. */
    @Test
    void anAuthorWhoIsNoLongerAnActiveAdminCannotDeactivate() throws Exception {
        String creatorId =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String creatorSession = this.sessions.create(creatorId, Role.CONTENT_CREATOR).token();
        assertThat(
                        this.users.changeStaffStatus(
                                this.adminId, AccountStatus.ACTIVE, AccountStatus.DEACTIVATED))
                .isTrue();

        assertThatThrownBy(() -> this.team.deactivate(this.adminId, creatorId))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                            assertThat(ex.getCode()).isEqualTo("ACCOUNT_DEACTIVATED");
                        });

        assertThat(user(creatorId).status()).isEqualTo(AccountStatus.ACTIVE);
        perform(get(STAFF_ME), creatorSession).andExpect(status().isOk());
    }

    /** A desativação apaga todos os links de uso único: o reset de antes não vale depois. */
    @Test
    void aResetLinkIssuedBeforeTheDeactivationIsDeadAfterTheReactivation() throws Exception {
        String creatorId =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        // Um link de redefinição e um de troca de e-mail emitidos antes da desativação.
        String reset = OpaqueTokens.generate();
        for (TokenPurpose purpose :
                new TokenPurpose[] {TokenPurpose.PASSWORD_RESET, TokenPurpose.EMAIL_CHANGE}) {
            this.tokenStore.insert(
                    new OneTimeToken(
                            OpaqueTokens.hash(
                                    purpose == TokenPurpose.PASSWORD_RESET
                                            ? reset
                                            : OpaqueTokens.generate()),
                            creatorId,
                            purpose,
                            "carla@example.com",
                            this.now,
                            this.now.plus(Duration.ofHours(1))));
        }

        deactivate(this.adminToken, creatorId).andExpect(status().isNoContent());
        assertThat(this.accounts.tokens.values()).noneMatch(t -> t.userId().equals(creatorId));
        reactivate(this.adminToken, creatorId).andExpect(status().isNoContent());

        expectProblem(
                this.mvc.perform(
                        post(RESET)
                                .header("X-Fluveny-Client-IP", this.ip)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", reset)
                                                .put("password", "outraSenha9")
                                                .toString())),
                410,
                "PASSWORD_RESET_LINK_INVALID");
        staffLogin("carla@example.com").andExpect(status().isOk());
    }

    /**
     * Pela rota, um Administrador ativo só pede a desativação de outro com os dois ativos: o último
     * ativo só aparece na corrida ({@link TeamAccountsIT}) ou com quem pede já fora da conta. Aqui,
     * o caso de uso com outro {@code actorId}: os {@code ADMIN} convidado e desativado não contam.
     */
    @Test
    void theLastActiveAdminCannotBeDeactivated() {
        account("convidado@example.com", "Conv", Role.ADMIN, AccountStatus.INVITED, null);
        account("antigo@example.com", "Antigo", Role.ADMIN, AccountStatus.DEACTIVATED);
        account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);

        assertThatThrownBy(() -> this.team.deactivate("0123456789abcdef01234567", this.adminId))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                            assertThat(ex.getCode()).isEqualTo("LAST_ACTIVE_ADMIN");
                        });

        assertThat(user(this.adminId).status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(sessionsOf(this.adminId)).allMatch(session -> session.revokedAt() == null);
    }

    @Test
    void anActiveAdminWithAnotherActiveAdminCanBeDeactivated() throws Exception {
        String other = account("outro@example.com", "Outro", Role.ADMIN, AccountStatus.ACTIVE);
        deactivate(this.adminToken, other).andExpect(status().isNoContent());
        assertThat(user(other).status()).isEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void anInvitedAdminIsNotTheLastActiveOne() throws Exception {
        String invited =
                account("conv@example.com", "Conv", Role.ADMIN, AccountStatus.INVITED, null);
        deactivate(this.adminToken, invited).andExpect(status().isNoContent());
        assertThat(user(invited).status()).isEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void unknownStudentOrAlreadyDeactivatedAccountsAre404() throws Exception {
        String student = account("aluno@example.com", "Aaron", Role.STUDENT, AccountStatus.ACTIVE);
        String gone =
                account(
                        "gone@example.com",
                        "Gone",
                        Role.CONTENT_CREATOR,
                        AccountStatus.DEACTIVATED);
        for (String id : new String[] {student, gone, "0123456789abcdef01234567", "não-é-id"}) {
            expectProblem(deactivate(this.adminToken, id), 404, "NOT_FOUND");
        }
        assertThat(user(student).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    // Reativar.

    @Test
    void aReactivatedAccountEntersWithTheSamePassword() throws Exception {
        String creatorId =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String hash = user(creatorId).passwordHash();
        deactivate(this.adminToken, creatorId).andExpect(status().isNoContent());

        reactivate(this.adminToken, creatorId).andExpect(status().isNoContent());

        assertThat(user(creatorId).status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(user(creatorId).passwordHash()).isEqualTo(hash);
        assertThat(this.accounts.outbox.all()).isEmpty();
        String setCookie =
                staffLogin("carla@example.com")
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.SET_COOKIE);
        String token = setCookie.substring("fluveny_session=".length(), setCookie.indexOf(';'));
        perform(get(STAFF_ME), token).andExpect(status().isOk());
    }

    @Test
    void anOldSessionOfAReactivatedAccountIsJustUnknown() throws Exception {
        String creatorId =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String old = this.sessions.create(creatorId, Role.CONTENT_CREATOR).token();
        deactivate(this.adminToken, creatorId).andExpect(status().isNoContent());
        reactivate(this.adminToken, creatorId).andExpect(status().isNoContent());
        expectProblem(perform(get(STAFF_ME), old), 401, "UNAUTHENTICATED");
    }

    @Test
    void anInviteDeactivatedBeforeTheSetupComesBackInvitedWithANewLink() throws Exception {
        create(this.adminToken, body("Carla", "carla@example.com", "CONTENT_CREATOR"))
                .andExpect(status().isCreated());
        String id = this.users.findByEmail("carla@example.com").orElseThrow().id();
        String first = token(mailsTo("carla@example.com").getFirst());
        deactivate(this.adminToken, id).andExpect(status().isNoContent());

        reactivate(this.adminToken, id).andExpect(status().isNoContent());

        assertThat(user(id).status()).isEqualTo(AccountStatus.INVITED);
        List<OutboxMail> mails = mailsTo("carla@example.com");
        assertThat(mails).hasSize(2);
        String second = token(mails.getLast());
        assertThat(second).isNotEqualTo(first);
        this.mvc
                .perform(
                        post(SETUP)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", second)
                                                .put("password", PASSWORD)
                                                .toString()))
                .andExpect(status().isNoContent());
        assertThat(user(id).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void reactivatingAnAccountThatIsNotDeactivatedIs404() throws Exception {
        String active =
                account("carla@example.com", "Carla", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String invited =
                account("conv@example.com", "Conv", Role.ADMIN, AccountStatus.INVITED, null);
        String student =
                account("aluno@example.com", "Aaron", Role.STUDENT, AccountStatus.DEACTIVATED);
        for (String id :
                new String[] {active, invited, student, this.adminId, "0123456789abcdef01234567"}) {
            expectProblem(reactivate(this.adminToken, id), 404, "NOT_FOUND");
        }
        assertThat(user(student).status()).isEqualTo(AccountStatus.DEACTIVATED);
        assertThat(this.accounts.outbox.all()).isEmpty();
    }

    // Autorização: as quatro rotas por papel e por posse.

    private List<MockHttpServletRequestBuilder> routes(String id) {
        return List.of(
                get(ACCOUNTS),
                post(ACCOUNTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Carla", "carla@example.com", "CONTENT_CREATOR").toString()),
                post(ACCOUNTS + "/" + id + "/deactivate"),
                post(ACCOUNTS + "/" + id + "/reactivate"));
    }

    @Test
    void anonymousIs401OnEveryRoute() throws Exception {
        String target =
                account("alvo@example.com", "Alvo", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        for (MockHttpServletRequestBuilder route : routes(target)) {
            expectProblem(
                            this.mvc.perform(route.header("X-Fluveny-Client", "web")),
                            401,
                            "UNAUTHENTICATED")
                    .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        }
        assertThat(user(target).status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(this.accounts.users).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "CONTENT_CREATOR"})
    void otherRolesAre403OnEveryRoute(String role) throws Exception {
        String target =
                account("alvo@example.com", "Alvo", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String caller =
                account("quem@example.com", "Quem", Role.valueOf(role), AccountStatus.ACTIVE);
        String token = this.sessions.create(caller, Role.valueOf(role)).token();
        for (MockHttpServletRequestBuilder route : routes(target)) {
            expectProblem(perform(route, token), 403, "ACCESS_DENIED");
        }
        // Nem sobre a própria conta.
        for (MockHttpServletRequestBuilder route : routes(caller)) {
            expectProblem(perform(route, token), 403, "ACCESS_DENIED");
        }
        assertThat(user(target).status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(this.accounts.users).hasSize(3);
    }

    @Test
    void anAdminReachesEveryRouteAndTheOwnIdOnlyRefusesTheDeactivation() throws Exception {
        String target =
                account("alvo@example.com", "Alvo", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        perform(get(ACCOUNTS), this.adminToken).andExpect(status().isOk());
        create(this.adminToken, body("Carla", "carla@example.com", "CONTENT_CREATOR"))
                .andExpect(status().isCreated());
        deactivate(this.adminToken, target).andExpect(status().isNoContent());
        reactivate(this.adminToken, target).andExpect(status().isNoContent());

        expectProblem(deactivate(this.adminToken, this.adminId), 409, "SELF_DEACTIVATION");
        // Reativar a própria conta ativa é só "não está desativada".
        expectProblem(reactivate(this.adminToken, this.adminId), 404, "NOT_FOUND");
    }

    @Test
    void aCookieWriteWithoutTheClientHeaderIs403() throws Exception {
        String target =
                account("alvo@example.com", "Alvo", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        expectProblem(
                this.mvc.perform(
                        post(ACCOUNTS + "/" + target + "/deactivate")
                                .cookie(new Cookie("fluveny_session", this.adminToken))),
                403,
                "CLIENT_HEADER_REQUIRED");
        assertThat(user(target).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    private ResultActions contentApprover(String token, String id, String body) throws Exception {
        return perform(
                put(ACCOUNTS + "/" + id + "/content-approver")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                token);
    }

    /** História 8.9: o Administrador marca e desmarca o Aprovador de conteúdo. */
    @Test
    void theAdminMarksAndUnmarksAContentApprover() throws Exception {
        String target =
                account("ana@example.com", "Ana", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String targetToken = this.sessions.create(target, Role.CONTENT_CREATOR).token();
        perform(get(STAFF_ME), targetToken)
                .andExpect(jsonPath("$.data.contentApprover").value(false));

        contentApprover(this.adminToken, target, "{\"contentApprover\":true}")
                .andExpect(status().isNoContent());
        assertThat(user(target).contentApprover()).isTrue();
        // Vale na próxima requisição, sem novo login.
        perform(get(STAFF_ME), targetToken)
                .andExpect(jsonPath("$.data.contentApprover").value(true));
        perform(get(ACCOUNTS), this.adminToken)
                .andExpect(
                        jsonPath("$.data[?(@.id == '" + target + "')].contentApprover")
                                .value(true));
        // Repetir é idempotente.
        contentApprover(this.adminToken, target, "{\"contentApprover\":true}")
                .andExpect(status().isNoContent());

        contentApprover(this.adminToken, target, "{\"contentApprover\":false}")
                .andExpect(status().isNoContent());
        assertThat(user(target).contentApprover()).isFalse();
        // A própria conta do Administrador também pode ser marcada.
        contentApprover(this.adminToken, this.adminId, "{\"contentApprover\":true}")
                .andExpect(status().isNoContent());
        assertThat(user(this.adminId).contentApprover()).isTrue();
    }

    @Test
    void theDeactivationClearsTheMarkAndTheReactivationDoesNotBringItBack() throws Exception {
        String target =
                account("ana@example.com", "Ana", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        contentApprover(this.adminToken, target, "{\"contentApprover\":true}")
                .andExpect(status().isNoContent());
        deactivate(this.adminToken, target).andExpect(status().isNoContent());
        assertThat(user(target).contentApprover()).isFalse();
        reactivate(this.adminToken, target).andExpect(status().isNoContent());
        assertThat(user(target).contentApprover()).isFalse();
    }

    @Test
    void onlyAnActiveOrInvitedStaffAccountTakesTheMark() throws Exception {
        String invited =
                account("conv@example.com", "Conv", Role.CONTENT_CREATOR, AccountStatus.INVITED);
        contentApprover(this.adminToken, invited, "{\"contentApprover\":true}")
                .andExpect(status().isNoContent());
        String deactivated =
                account("des@example.com", "Des", Role.CONTENT_CREATOR, AccountStatus.DEACTIVATED);
        String student = account("aluno@example.com", "Aluno", Role.STUDENT, AccountStatus.ACTIVE);
        for (String id :
                new String[] {deactivated, student, "nao-e-id", new ObjectId().toHexString()}) {
            expectProblem(
                    contentApprover(this.adminToken, id, "{\"contentApprover\":true}"),
                    404,
                    "NOT_FOUND");
        }
        assertThat(user(deactivated).contentApprover()).isFalse();
        assertThat(user(student).contentApprover()).isFalse();
        for (String body : new String[] {"{}", "{\"contentApprover\":true,\"x\":1}"}) {
            expectProblem(
                    contentApprover(this.adminToken, invited, body), 400, "VALIDATION_FAILED");
        }
    }

    @Test
    void onlyTheAdminSetsTheMark() throws Exception {
        String creator =
                account("ana@example.com", "Ana", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String creatorToken = this.sessions.create(creator, Role.CONTENT_CREATOR).token();
        expectProblem(
                contentApprover(creatorToken, creator, "{\"contentApprover\":true}"),
                403,
                "ACCESS_DENIED");
        expectProblem(
                this.mvc.perform(
                        put(ACCOUNTS + "/" + creator + "/content-approver")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"contentApprover\":true}")),
                401,
                "UNAUTHENTICATED");
        assertThat(user(creator).contentApprover()).isFalse();
    }
}
