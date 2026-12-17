package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.auth.infrastructure.SessionStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contas da equipe contra o Mongo 8 em replica set (história 4.3, FR-32, AD-13): a desativação numa
 * transação com o tratador de {@code auth}, as sessões encerradas no banco e a corrida dos dois
 * últimos Administradores ativos, que se desativam ao mesmo tempo (um {@code 204}, um {@code 409},
 * e sobra um Administrador ativo).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
@TestPropertySource(properties = "fluveny.mail.dispatch.enabled=false")
class TeamAccountsIT {

    private static final String ACCOUNTS = "/api/v1/team/accounts";

    @Autowired private MockMvc mvc;

    @Autowired private MongoTemplate mongo;

    @Autowired private UserStore users;

    @Autowired private Sessions sessions;

    @Autowired private TeamAccounts team;

    /** O real, trocado por uma falha só no teste da transação desfeita. */
    @MockitoSpyBean private SessionStore sessionStore;

    @BeforeEach
    void clean() {
        for (String collection : List.of("users", "sessions", "one_time_tokens", "mail_outbox")) {
            this.mongo.remove(new Query(), collection);
        }
    }

    private String staff(String email, Role role, AccountStatus status) {
        return staff(email, "Equipe", role, status);
    }

    private String staff(String email, String name, Role role, AccountStatus status) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return this.users
                .insert(
                        new User(
                                null,
                                email,
                                "hash",
                                null,
                                role,
                                status,
                                java.util.UUID.randomUUID(),
                                name,
                                null,
                                null,
                                null,
                                null,
                                now,
                                now,
                                null,
                                null))
                .orElseThrow();
    }

    private String session(String userId, Role role) {
        return this.sessions.create(userId, role).token();
    }

    private int deactivate(String token, String id) throws Exception {
        return this.mvc
                .perform(
                        post(ACCOUNTS + "/" + id + "/deactivate")
                                .cookie(new Cookie("fluveny_session", token))
                                .header("X-Fluveny-Client", "web"))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private int reactivate(String token, String id) throws Exception {
        return this.mvc
                .perform(
                        post(ACCOUNTS + "/" + id + "/reactivate")
                                .cookie(new Cookie("fluveny_session", token))
                                .header("X-Fluveny-Client", "web"))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private long tokensOf(String id) {
        return this.mongo
                .getCollection("one_time_tokens")
                .countDocuments(new Document("userId", new ObjectId(id)));
    }

    private String statusOf(String id) {
        return this.mongo
                .getCollection("users")
                .find(new Document("_id", new ObjectId(id)))
                .first()
                .getString("status");
    }

    private long activeAdmins() {
        return this.mongo
                .getCollection("users")
                .countDocuments(new Document("role", "ADMIN").append("status", "ACTIVE"));
    }

    @Test
    void theDeactivationEndsEverySessionInTheSameTransaction() throws Exception {
        String admin = staff("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String creator = staff("carla@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String adminToken = session(admin, Role.ADMIN);
        String first = session(creator, Role.CONTENT_CREATOR);
        session(creator, Role.CONTENT_CREATOR);

        assertThat(deactivate(adminToken, creator)).isEqualTo(204);

        assertThat(statusOf(creator)).isEqualTo("DEACTIVATED");
        List<Document> creatorSessions = new ArrayList<>();
        this.mongo
                .getCollection("sessions")
                .find(new Document("userId", new ObjectId(creator)))
                .into(creatorSessions);
        assertThat(creatorSessions).hasSize(2).allMatch(s -> s.getDate("revokedAt") != null);
        assertThat(
                        this.mongo
                                .getCollection("sessions")
                                .countDocuments(
                                        new Document("userId", new ObjectId(admin))
                                                .append("revokedAt", null)))
                .isEqualTo(1);
        this.mvc
                .perform(get("/api/v1/staff/me").cookie(new Cookie("fluveny_session", first)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DEACTIVATED"));
    }

    /** O último Administrador ativo, sob concorrência: a escrita condicional decide. */
    @RepeatedTest(10)
    void twoLastAdminsDeactivatingEachOtherLeaveOneActive() throws Exception {
        String a = staff("a@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String b = staff("b@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        staff("c@example.com", Role.ADMIN, AccountStatus.INVITED);
        String tokenA = session(a, Role.ADMIN);
        String tokenB = session(b, Role.ADMIN);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> aDeactivatesB =
                    pool.submit(() -> {
                        start.await();
                        return deactivate(tokenA, b);
                    });
            Future<Integer> bDeactivatesA =
                    pool.submit(() -> {
                        start.await();
                        return deactivate(tokenB, a);
                    });
            start.countDown();
            List<Integer> statuses = List.of(aDeactivatesB.get(), bDeactivatesA.get());

            // Um vence; o outro dá 409 (perdeu a corrida na escrita) ou 401 (a sessão dele já
            // tinha sido encerrada quando a requisição foi autenticada).
            assertThat(statuses).containsOnlyOnce(204);
            assertThat(statuses).anyMatch(code -> code == 409 || code == 401);
        } finally {
            pool.shutdownNow();
        }
        assertThat(activeAdmins()).isEqualTo(1);
    }

    /** Duas desativações do mesmo par por Administradores diferentes, com um terceiro ativo. */
    @Test
    void withThreeActiveAdminsTwoSimultaneousDeactivationsBothPassAndOneRemains() throws Exception {
        String a = staff("a@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String b = staff("b@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String c = staff("c@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String tokenC = session(c, Role.ADMIN);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> first =
                    pool.submit(() -> {
                        start.await();
                        return deactivate(tokenC, a);
                    });
            Future<Integer> second =
                    pool.submit(() -> {
                        start.await();
                        return deactivate(tokenC, b);
                    });
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactly(204, 204);
        } finally {
            pool.shutdownNow();
        }
        assertThat(activeAdmins()).isEqualTo(1);
        assertThat(statusOf(c)).isEqualTo("ACTIVE");
    }

    /** A desativação e a reativação, e o cookie de antes: a leitura do {@code revokedAt}. */
    @Test
    void anOldCookieAfterDeactivationAndReactivationIsJustUnauthenticated() throws Exception {
        String admin = staff("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String creator = staff("carla@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String adminToken = session(admin, Role.ADMIN);
        String old = session(creator, Role.CONTENT_CREATOR);

        assertThat(deactivate(adminToken, creator)).isEqualTo(204);
        assertThat(reactivate(adminToken, creator)).isEqualTo(204);

        assertThat(statusOf(creator)).isEqualTo("ACTIVE");
        this.mvc
                .perform(get("/api/v1/staff/me").cookie(new Cookie("fluveny_session", old)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** A lista contra o Mongo: a equipe em cada status, na ordem, e o Aluno fora. */
    @Test
    void theListReadsTheTeamFromMongoInOrderWithoutStudents() throws Exception {
        String admin = staff("admin@example.com", "Bia", Role.ADMIN, AccountStatus.ACTIVE);
        staff("bruno@example.com", "Bruno", Role.CONTENT_CREATOR, AccountStatus.DEACTIVATED);
        staff("angela@example.com", "Ângela", Role.CONTENT_CREATOR, AccountStatus.INVITED);
        staff("aluno@example.com", "Aaron", Role.STUDENT, AccountStatus.ACTIVE);

        this.mvc
                .perform(
                        get(ACCOUNTS)
                                .cookie(new Cookie("fluveny_session", session(admin, Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].name").value("Ângela"))
                .andExpect(jsonPath("$.data[0].status").value("INVITED"))
                .andExpect(jsonPath("$.data[1].name").value("Bia"))
                .andExpect(jsonPath("$.data[1].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[2].name").value("Bruno"))
                .andExpect(jsonPath("$.data[2].status").value("DEACTIVATED"));
    }

    /** O último Administrador ativo sem corrida: convidado e desativado não contam. */
    @Test
    void theOnlyActiveAdminIs409WithoutARace() {
        String only = staff("a@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        staff("b@example.com", Role.ADMIN, AccountStatus.INVITED);
        String gone = staff("c@example.com", Role.ADMIN, AccountStatus.DEACTIVATED);
        String sessionOfOnly = session(only, Role.ADMIN);

        // Pela rota, só um Administrador ativo chama: aqui, o caso de uso com o desativado.
        assertThatThrownBy(() -> this.team.deactivate(gone, only))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                            assertThat(ex.getCode()).isEqualTo("LAST_ACTIVE_ADMIN");
                        });

        assertThat(statusOf(only)).isEqualTo("ACTIVE");
        assertThat(activeAdmins()).isEqualTo(1);
        assertThat(
                        this.mongo
                                .getCollection("sessions")
                                .countDocuments(
                                        new Document("userId", new ObjectId(only))
                                                .append("revokedAt", null)))
                .isEqualTo(1);
        assertThat(sessionOfOnly).isNotBlank();
    }

    /**
     * Três Administradores se desativam em cruz (A→B, B→C, C→A): quem já foi desativado não
     * desativa ninguém, então no máximo dois passam e sobra ao menos um ativo.
     */
    @RepeatedTest(5)
    void threeAdminsDeactivatingInACrossLeaveTheInvariant() throws Exception {
        String a = staff("a@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String b = staff("b@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String c = staff("c@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String tokenA = session(a, Role.ADMIN);
        String tokenB = session(b, Role.ADMIN);
        String tokenC = session(c, Role.ADMIN);

        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Integer> statuses;
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> calls =
                    List.of(
                            pool.submit(() -> {
                                start.await();
                                return deactivate(tokenA, b);
                            }),
                            pool.submit(() -> {
                                start.await();
                                return deactivate(tokenB, c);
                            }),
                            pool.submit(() -> {
                                start.await();
                                return deactivate(tokenC, a);
                            }));
            start.countDown();
            statuses = new ArrayList<>();
            for (Future<Integer> call : calls) {
                statuses.add(call.get());
            }
        } finally {
            pool.shutdownNow();
        }
        long passed = statuses.stream().filter(code -> code == 204).count();
        assertThat(statuses).allMatch(code -> code == 204 || code == 401 || code == 409);
        assertThat(passed).isBetween(1L, 2L);
        assertThat(activeAdmins()).isEqualTo(3 - passed).isGreaterThanOrEqualTo(1);
    }

    /** Um tratador que falha desfaz a desativação: o status e os links ficam como estavam. */
    @Test
    void aFailingSessionRevocationUndoesTheDeactivation() throws Exception {
        String admin = staff("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String adminToken = session(admin, Role.ADMIN);
        this.mvc
                .perform(
                        post(ACCOUNTS)
                                .cookie(new Cookie("fluveny_session", adminToken))
                                .header("X-Fluveny-Client", "web")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"Carla\",\"email\":\"carla@example.com\","
                                                + "\"role\":\"CONTENT_CREATOR\"}"))
                .andExpect(status().isCreated());
        String invited = this.users.findByEmail("carla@example.com").orElseThrow().id();
        String creator = staff("davi@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        String creatorSession = session(creator, Role.CONTENT_CREATOR);
        assertThat(tokensOf(invited)).isEqualTo(1);
        doThrow(new IllegalStateException("sessions fora do ar"))
                .when(this.sessionStore)
                .revokeByUser(any(), any());

        assertThat(deactivate(adminToken, invited)).isEqualTo(500);
        assertThat(deactivate(adminToken, creator)).isEqualTo(500);

        assertThat(statusOf(invited)).isEqualTo("INVITED");
        assertThat(tokensOf(invited)).isEqualTo(1);
        assertThat(statusOf(creator)).isEqualTo("ACTIVE");
        this.mvc
                .perform(
                        get("/api/v1/staff/me")
                                .cookie(new Cookie("fluveny_session", creatorSession)))
                .andExpect(status().isOk());
    }

    /** O convite numa transação: o e-mail ocupado não deixa conta, link nem e-mail. */
    @Test
    void anInviteWithATakenEmailLeavesNothing() throws Exception {
        String admin = staff("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        staff("aluno@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        String body = "{\"name\":\"Carla\",\"email\":\"Aluno@Example.com\",\"role\":\"ADMIN\"}";
        this.mvc
                .perform(
                        post(ACCOUNTS)
                                .cookie(new Cookie("fluveny_session", session(admin, Role.ADMIN)))
                                .header("X-Fluveny-Client", "web")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        assertThat(this.mongo.getCollection("users").countDocuments()).isEqualTo(2);
        assertThat(this.mongo.getCollection("one_time_tokens").countDocuments()).isZero();
        assertThat(this.mongo.getCollection("mail_outbox").countDocuments()).isZero();
    }

    /** História 8.9: a marca só vale para conta da equipe ativa ou convidada. */
    @Test
    void theContentApproverMarkSkipsDeactivatedStaffAndStudents() {
        String deactivated =
                staff("des@example.com", Role.CONTENT_CREATOR, AccountStatus.DEACTIVATED);
        String student = staff("aluno@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        String creator = staff("ana@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        assertThat(this.users.setContentApprover(deactivated, true)).isFalse();
        assertThat(this.users.setContentApprover(student, true)).isFalse();
        assertThat(this.users.setContentApprover(creator, true)).isTrue();
        for (String id : new String[] {deactivated, student}) {
            assertThat(
                            this.mongo
                                    .findById(
                                            new org.bson.types.ObjectId(id),
                                            Document.class,
                                            "users")
                                    .containsKey("contentApprover"))
                    .isFalse();
        }
        assertThat(this.users.findById(creator).orElseThrow().contentApprover()).isTrue();
    }

    /** História 8.9: a desativação tira a marca na mesma escrita; reativar não devolve. */
    @Test
    void theDeactivationClearsTheContentApproverMark() throws Exception {
        String admin = staff("admin@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        String creator = staff("ana@example.com", Role.CONTENT_CREATOR, AccountStatus.ACTIVE);
        assertThat(this.users.setContentApprover(creator, true)).isTrue();
        String token = session(admin, Role.ADMIN);
        assertThat(deactivate(token, creator)).isEqualTo(204);
        assertThat(
                        this.mongo
                                .findById(
                                        new org.bson.types.ObjectId(creator),
                                        Document.class,
                                        "users")
                                .containsKey("contentApprover"))
                .isFalse();
        assertThat(reactivate(token, creator)).isEqualTo(204);
        assertThat(this.users.findById(creator).orElseThrow().contentApprover()).isFalse();
    }
}
