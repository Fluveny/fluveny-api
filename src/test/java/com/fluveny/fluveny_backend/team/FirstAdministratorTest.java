package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.TestAppUrl;
import com.fluveny.fluveny_backend.account.AccountSetup;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.Passwords;
import com.fluveny.fluveny_backend.account.infrastructure.OneTimeToken;
import com.fluveny.fluveny_backend.account.infrastructure.TokenPurpose;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import com.fluveny.fluveny_backend.auth.MutableClock;
import com.fluveny.fluveny_backend.mail.MailPriority;
import com.fluveny.fluveny_backend.mail.infrastructure.OutboxMail;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Primeiro Administrador e definição de senha (história 4.1): uma linha da matriz por teste, sem
 * Mongo ({@link InMemoryAccounts}), com um relógio que o teste controla. O runner já rodou na
 * partida do contexto; cada teste limpa tudo e chama o {@link BootstrapAdministrator#bootstrap()}
 * direto.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, FirstAdministratorTest.Config.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.bootstrap.admin-email= Coordenacao@Example.com ",
        })
@ExtendWith(OutputCaptureExtension.class)
class FirstAdministratorTest {

    private static final String EMAIL = "coordenacao@example.com";

    private static final String SETUP = "/api/v1/auth/password-setup";

    private static final String PASSWORD = "senhaForte9";

    private static final Instant BASE = Instant.parse("2026-12-04T12:00:00Z");

    private static final Pattern LINK =
            Pattern.compile(
                    Pattern.quote(TestAppUrl.URL + "/definir-senha?token=")
                            + "([A-Za-z0-9_-]{43})\\n");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private MockMvc mvc;

    @Autowired private InMemoryAccounts accounts;

    @Autowired private UserStore users;

    @Autowired private Passwords passwords;

    @Autowired private MutableClock clock;

    @Autowired private BootstrapAdministrator runner;

    @Autowired private AccountSetup setup;

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(BASE);
        }
    }

    @BeforeEach
    void reset() {
        this.accounts.clear();
        this.clock.set(BASE);
    }

    private List<User> admins() {
        return this.accounts.users.values().stream().filter(u -> u.role() == Role.ADMIN).toList();
    }

    private List<OutboxMail> mails() {
        return this.accounts.outbox.all();
    }

    private String tokenOf(OutboxMail mail) {
        Matcher matcher = LINK.matcher(mail.text());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String insert(String email, Role role, AccountStatus status) {
        return this.users
                .insert(
                        new User(
                                null,
                                email,
                                this.passwords.hash(PASSWORD),
                                (role == Role.STUDENT) ? LocalDate.of(1995, 5, 20) : null,
                                role,
                                status,
                                UUID.randomUUID(),
                                "Ana",
                                null,
                                null,
                                null,
                                null,
                                BASE,
                                BASE,
                                null,
                                null))
                .orElseThrow();
    }

    private ResultActions setUp(String token, String password) throws Exception {
        return this.mvc.perform(
                post(SETUP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                MAPPER.createObjectNode()
                                        .put("token", token)
                                        .put("password", password)
                                        .toString()));
    }

    @Test
    void theFirstStartCreatesTheInvitedAdministratorAndQueuesOneMail() {
        this.runner.bootstrap();

        assertThat(admins()).hasSize(1);
        User admin = admins().getFirst();
        assertThat(admin.email()).isEqualTo(EMAIL);
        assertThat(admin.status()).isEqualTo(AccountStatus.INVITED);
        assertThat(admin.passwordHash()).isNull();
        assertThat(admin.birthDate()).isNull();
        assertThat(admin.name()).isNull();
        assertThat(admin.termsVersion()).isNull();
        assertThat(admin.privacyVersion()).isNull();
        assertThat(admin.termsAcceptedAt()).isNull();
        assertThat(admin.emailVerifiedAt()).isNull();
        assertThat(admin.metricsId()).isNotNull();

        assertThat(mails()).hasSize(1);
        OutboxMail mail = mails().getFirst();
        assertThat(mail.to()).isEqualTo(EMAIL);
        assertThat(mail.subject()).isEqualTo("Set your Fluveny password");
        assertThat(mail.priority()).isEqualTo(MailPriority.HIGH);
        assertThat(mail.text()).startsWith("Hi!\n");
        String token = tokenOf(mail);

        assertThat(this.accounts.tokens.values()).hasSize(1);
        OneTimeToken stored = this.accounts.tokens.values().iterator().next();
        assertThat(stored.tokenHash()).isEqualTo(OpaqueTokens.hash(token)).isNotEqualTo(token);
        assertThat(stored.purpose()).isEqualTo(TokenPurpose.ACCOUNT_SETUP);
        assertThat(stored.userId()).isEqualTo(admin.id());
        assertThat(stored.expiresAt()).isEqualTo(BASE.plus(Duration.ofDays(7)));
    }

    @Test
    void startingAgainWithTheLinkStillValidCreatesAndSendsNothing() {
        this.runner.bootstrap();
        this.runner.bootstrap();
        this.clock.advance(Duration.ofDays(7).minusMillis(1));
        this.runner.bootstrap();

        assertThat(admins()).hasSize(1);
        assertThat(mails()).hasSize(1);
        assertThat(this.accounts.tokens).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"ACTIVE", "DEACTIVATED"})
    void anyExistingAdministratorStopsTheRunner(AccountStatus status) {
        insert("outra@example.com", Role.ADMIN, status);

        this.runner.bootstrap();

        assertThat(admins()).hasSize(1);
        assertThat(admins().getFirst().email()).isEqualTo("outra@example.com");
        assertThat(mails()).isEmpty();
        assertThat(this.accounts.tokens).isEmpty();
    }

    @Test
    void anExpiredLinkOfThePendingInviteIsRenewedOnce() throws Exception {
        this.runner.bootstrap();
        String first = tokenOf(mails().getFirst());
        this.clock.advance(Duration.ofDays(7));

        this.runner.bootstrap();
        this.runner.bootstrap();

        assertThat(admins()).hasSize(1);
        assertThat(mails()).hasSize(2);
        assertThat(this.accounts.tokens).hasSize(1);
        String second = tokenOf(mails().getLast());
        assertThat(second).isNotEqualTo(first);
        setUp(first, PASSWORD)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        setUp(second, PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void withTwoAdministratorsAnInvitedOneIsNotRenewed() {
        this.runner.bootstrap();
        insert("outra@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        this.clock.advance(Duration.ofDays(8));

        this.runner.bootstrap();

        assertThat(mails()).hasSize(1);
    }

    @Test
    void anEmailOfAnotherAccountCreatesNothingAndTheLogHasNoEmail(CapturedOutput output) {
        insert(EMAIL, Role.STUDENT, AccountStatus.ACTIVE);

        this.runner.bootstrap();

        assertThat(admins()).isEmpty();
        assertThat(mails()).isEmpty();
        assertThat(this.accounts.tokens).isEmpty();
        assertThat(output.getOut() + output.getErr())
                .contains("já pertence a outra conta")
                .doesNotContainIgnoringCase(EMAIL);
    }

    @Test
    void anEmailThatIsNotAnEmailCreatesNothing(CapturedOutput output) {
        new BootstrapAdministrator(this.setup, "coordenacao").bootstrap();

        assertThat(admins()).isEmpty();
        assertThat(mails()).isEmpty();
        assertThat(output.getOut() + output.getErr()).contains("não parece um e-mail");
    }

    @Test
    void settingThePasswordActivatesTheAccountAndKillsTheLink() throws Exception {
        this.runner.bootstrap();
        String token = tokenOf(mails().getFirst());
        this.clock.advance(Duration.ofHours(1));

        setUp(token, PASSWORD).andExpect(status().isNoContent());

        User admin = admins().getFirst();
        assertThat(admin.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(admin.emailVerifiedAt()).isEqualTo(BASE.plus(Duration.ofHours(1)));
        assertThat(this.passwords.matches(PASSWORD, admin.passwordHash())).isTrue();
        assertThat(this.accounts.tokens).isEmpty();
        assertThat(this.accounts.sessions).isEmpty();
        setUp(token, "outraSenha9")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        assertThat(this.passwords.matches(PASSWORD, admins().getFirst().passwordHash())).isTrue();
        // Ativo, o Administrador não recebe outro link na próxima partida.
        this.clock.advance(Duration.ofDays(30));
        this.runner.bootstrap();
        assertThat(mails()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"curta1", "semnumeros", "12345678"})
    void aPasswordOutsideTheRuleIs400AndKeepsTheToken(String weak) throws Exception {
        this.runner.bootstrap();
        String token = tokenOf(mails().getFirst());

        setUp(token, weak)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));

        assertThat(this.accounts.tokens).hasSize(1);
        assertThat(admins().getFirst().status()).isEqualTo(AccountStatus.INVITED);
        setUp(token, PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void anExpiredLinkIs410() throws Exception {
        this.runner.bootstrap();
        String token = tokenOf(mails().getFirst());
        this.clock.advance(Duration.ofDays(7));

        setUp(token, PASSWORD)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        assertThat(admins().getFirst().status()).isEqualTo(AccountStatus.INVITED);
    }

    @Test
    void anUnknownTokenIs410() throws Exception {
        setUp(OpaqueTokens.generate(), PASSWORD)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
    }

    @Test
    void aPasswordResetTokenIs410OnTheSetupRoute() throws Exception {
        String userId = insert("ana@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        String token = OpaqueTokens.generate();
        this.accounts.tokens.put(
                OpaqueTokens.hash(token),
                new OneTimeToken(
                        OpaqueTokens.hash(token),
                        userId,
                        TokenPurpose.PASSWORD_RESET,
                        "ana@example.com",
                        BASE,
                        BASE.plus(Duration.ofHours(1))));

        setUp(token, PASSWORD)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        // O link de redefinição segue intacto.
        assertThat(this.accounts.tokens).hasSize(1);
    }

    @Test
    void anAccountThatIsNoLongerInvitedIs410AndTheTokenIsSpent() throws Exception {
        this.runner.bootstrap();
        String token = tokenOf(mails().getFirst());
        User admin = admins().getFirst();
        this.accounts.replace(
                new User(
                        admin.id(),
                        admin.email(),
                        null,
                        null,
                        Role.ADMIN,
                        AccountStatus.DEACTIVATED,
                        admin.metricsId(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        admin.createdAt(),
                        null,
                        null,
                        null));

        setUp(token, PASSWORD)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        assertThat(this.accounts.tokens).isEmpty();
        assertThat(admins().getFirst().passwordHash()).isNull();
    }

    @Test
    void theBodyIsClosed() throws Exception {
        this.runner.bootstrap();
        String token = tokenOf(mails().getFirst());

        this.mvc
                .perform(
                        post(SETUP)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        MAPPER.createObjectNode()
                                                .put("token", token)
                                                .put("password", PASSWORD)
                                                .put("role", "ADMIN")
                                                .toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(this.accounts.tokens).hasSize(1);
    }

    @Test
    void aTokenLongerThan128Is400() throws Exception {
        setUp("a".repeat(129), PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
