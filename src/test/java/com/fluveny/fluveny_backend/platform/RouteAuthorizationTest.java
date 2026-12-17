package com.fluveny.fluveny_backend.platform;

import static com.fluveny.fluveny_backend.platform.ProblemFormatTest.expectProblem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.NewStudent;
import com.fluveny.fluveny_backend.account.RegisterStudent;
import com.fluveny.fluveny_backend.account.RegisteredStudent;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.auth.Sessions;
import com.fluveny.fluveny_backend.platform.security.Role;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Deny-by-default e hierarquia de papéis (AD-12): linhas da matriz da história 1.2, e a sessão de
 * verdade do Aluno (história 2.1).
 */
@PlatformWebTest
class RouteAuthorizationTest {

    @Autowired private MockMvc mvc;

    @Autowired private RegisterStudent register;

    @Autowired private Sessions sessions;

    @Autowired private UserStore users;

    @Test
    void metaIsPublic() throws Exception {
        this.mvc
                .perform(get("/api/v1/meta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.minAppVersion").value("0.0.0"))
                // Os Tipos do learning (1.11, 1.13 a 1.19), com a tag v0.1.0 do App (1.20), e
                // as variantes V/F e Guess Who da Escolha, com a tag v0.2.0 (3.1), e os Tipos e
                // variantes do Épico 3, com a tag v0.3.0, e a imagem remote, com a v0.4.0 (8.6).
                .andExpect(jsonPath("$.data.activityTypes.length()").value(20))
                .andExpect(jsonPath("$.data.activityTypes[9].type").value("choice:truefalse"))
                .andExpect(jsonPath("$.data.activityTypes[10].type").value("choice:guesswho"))
                // História 3.2: o Avatar, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[11].type").value("avatar"))
                .andExpect(jsonPath("$.data.activityTypes[11].sinceAppVersion").value("0.3.0"))
                // História 3.3: a Leitura, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[12].type").value("reading"))
                .andExpect(jsonPath("$.data.activityTypes[12].sinceAppVersion").value("0.3.0"))
                // História 3.4: o Swipe, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[13].type").value("swipe"))
                .andExpect(jsonPath("$.data.activityTypes[13].sinceAppVersion").value("0.3.0"))
                // História 3.5: o Build a Sentence, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[14].type").value("build"))
                .andExpect(jsonPath("$.data.activityTypes[14].sinceAppVersion").value("0.3.0"))
                // História 3.6: a Fala com escolhas, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[15].type").value("speech:personalized"))
                .andExpect(jsonPath("$.data.activityTypes[15].sinceAppVersion").value("0.3.0"))
                // História 3.7: a ficha do perfil das Lacunas, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[16].type").value("gaps:profile"))
                .andExpect(jsonPath("$.data.activityTypes[16].sinceAppVersion").value("0.3.0"))
                // História 3.8: a Escolha pelo gosto, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[17].type").value("choice:personalized"))
                .andExpect(jsonPath("$.data.activityTypes[17].sinceAppVersion").value("0.3.0"))
                // História 3.11: o Diagrama de Venn, no fim, com a tag v0.3.0 do App.
                .andExpect(jsonPath("$.data.activityTypes[18].type").value("venn"))
                .andExpect(jsonPath("$.data.activityTypes[18].sinceAppVersion").value("0.3.0"))
                .andExpect(jsonPath("$.data.activityTypes[0].type").value("choice"))
                .andExpect(jsonPath("$.data.activityTypes[0].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[1].type").value("dialogue"))
                .andExpect(jsonPath("$.data.activityTypes[1].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[2].type").value("cards"))
                .andExpect(jsonPath("$.data.activityTypes[2].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[3].type").value("expression"))
                .andExpect(jsonPath("$.data.activityTypes[3].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[4].type").value("speech"))
                .andExpect(jsonPath("$.data.activityTypes[4].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[5].type").value("match"))
                .andExpect(jsonPath("$.data.activityTypes[5].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[6].type").value("gaps"))
                .andExpect(jsonPath("$.data.activityTypes[6].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[7].type").value("free"))
                .andExpect(jsonPath("$.data.activityTypes[7].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.data.activityTypes[8].type").value("grammar"))
                .andExpect(jsonPath("$.data.activityTypes[8].sinceAppVersion").value("0.1.0"))
                .andExpect(jsonPath("$.message").doesNotExist());
    }

    @Test
    void apiDocsArePublic() throws Exception {
        this.mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }

    @Test
    void undeclaredRouteIsUnauthorizedForAnonymous() throws Exception {
        expectProblem(this.mvc.perform(get("/test/undeclared")), 401, "ACCESS_DENIED")
                .andExpect(jsonPath("$.title").value("Não autenticado"))
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
    }

    @Test
    void undeclaredRouteIsForbiddenEvenForAdmin() throws Exception {
        expectProblem(
                        this.mvc.perform(get("/test/undeclared").with(user("a").roles("ADMIN"))),
                        403,
                        "ACCESS_DENIED")
                .andExpect(jsonPath("$.title").value("Acesso negado"));
    }

    @Test
    void roleRouteIsUnauthenticatedForAnonymous() throws Exception {
        expectProblem(this.mvc.perform(get("/test/roles/admin")), 401, "UNAUTHENTICATED")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/test/conflicting", "/test/empty-roles", "/test/router"})
    void invalidDeclarationsAndNonMethodHandlersAreDenied(String path) throws Exception {
        expectProblem(this.mvc.perform(get(path)), 401, "ACCESS_DENIED");
        expectProblem(
                this.mvc.perform(get(path).with(user("a").roles("ADMIN"))), 403, "ACCESS_DENIED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config"})
    void apiDocsPathsArePublic(String path) throws Exception {
        this.mvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void adminReachesContentCreatorRoutes() throws Exception {
        this.mvc
                .perform(get("/test/roles/creator").with(user("a").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("creator"));
    }

    @Test
    void contentCreatorCannotReachAdminRoutes() throws Exception {
        expectProblem(
                this.mvc.perform(get("/test/roles/admin").with(user("c").roles("CONTENT_CREATOR"))),
                403,
                "ACCESS_DENIED");
    }

    @Test
    void studentCannotReachAdminRoutes() throws Exception {
        expectProblem(
                this.mvc.perform(get("/test/roles/admin").with(user("s").roles("STUDENT"))),
                403,
                "ACCESS_DENIED");
    }

    @Test
    void studentIsOutsideTheHierarchy() throws Exception {
        expectProblem(
                this.mvc.perform(get("/test/roles/student").with(user("a").roles("ADMIN"))),
                403,
                "ACCESS_DENIED");
        this.mvc
                .perform(get("/test/roles/student").with(user("s").roles("STUDENT")))
                .andExpect(status().isOk());
    }

    /**
     * Sem {@code FLUVENY_DEPLOY_TOKEN_SHA256}, nenhum token entra (história 1.7), e o Bearer que
     * ninguém reconhece é 401 (história 2.1).
     */
    @Test
    void withoutTheDeployHashEveryTokenIsDenied() throws Exception {
        expectProblem(
                        this.mvc.perform(
                                get("/test/roles/deploy")
                                        .header("Authorization", "Bearer qualquer-token")),
                        401,
                        "UNAUTHENTICATED")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        expectProblem(this.mvc.perform(get("/test/roles/deploy")), 401, "UNAUTHENTICATED");
    }

    /** A sessão de verdade (história 2.1): o Aluno do cadastro, pelo Bearer e pelo cookie. */
    @Test
    void aRealStudentSessionReachesOnlyStudentRoutes() throws Exception {
        RegisteredStudent student =
                this.register.register(
                        new NewStudent(
                                UUID.randomUUID() + "@example.com",
                                "senha123",
                                LocalDate.of(1995, 5, 20),
                                null,
                                "0.1",
                                "0.2"));
        String token = this.sessions.create(student.userId(), student.role()).token();
        String bearer = "Bearer " + token;

        this.mvc
                .perform(get("/test/roles/student").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("student"));
        this.mvc
                .perform(get("/test/roles/student").cookie(new Cookie("fluveny_session", token)))
                .andExpect(status().isOk());
        for (String path :
                new String[] {"/test/roles/admin", "/test/roles/creator", "/test/roles/deploy"}) {
            expectProblem(
                    this.mvc.perform(get(path).header("Authorization", bearer)),
                    403,
                    "ACCESS_DENIED");
        }
        expectProblem(
                this.mvc.perform(get("/test/undeclared").header("Authorization", bearer)),
                403,
                "ACCESS_DENIED");
    }

    private String staff(Role role, AccountStatus status) {
        Instant now = Instant.now();
        return this.users
                .insert(
                        new User(
                                null,
                                UUID.randomUUID() + "@example.com",
                                "hash",
                                null,
                                role,
                                status,
                                null,
                                "Equipe",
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

    /** A sessão de verdade da equipe (história 4.2): a hierarquia vale com o papel da conta. */
    @Test
    void aRealAdminSessionReachesAdminAndCreatorRoutesButNotTheStudents() throws Exception {
        String token =
                this.sessions.create(staff(Role.ADMIN, AccountStatus.ACTIVE), Role.ADMIN).token();
        for (String path : new String[] {"/test/roles/admin", "/test/roles/creator"}) {
            this.mvc
                    .perform(get(path).cookie(new Cookie("fluveny_session", token)))
                    .andExpect(status().isOk());
        }
        this.mvc
                .perform(get("/api/v1/staff/me").cookie(new Cookie("fluveny_session", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andExpect(jsonPath("$.data.name").value("Equipe"));
        for (String path :
                new String[] {"/test/roles/student", "/test/roles/deploy", "/api/v1/students/me"}) {
            expectProblem(
                    this.mvc.perform(get(path).cookie(new Cookie("fluveny_session", token))),
                    403,
                    "ACCESS_DENIED");
        }
    }

    @Test
    void aRealCreatorSessionReachesCreatorRoutesOnly() throws Exception {
        String bearer =
                "Bearer "
                        + this.sessions
                                .create(
                                        staff(Role.CONTENT_CREATOR, AccountStatus.ACTIVE),
                                        Role.CONTENT_CREATOR)
                                .token();
        this.mvc
                .perform(get("/test/roles/creator").header("Authorization", bearer))
                .andExpect(status().isOk());
        this.mvc
                .perform(get("/api/v1/staff/me").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("CONTENT_CREATOR"))
                .andExpect(jsonPath("$.data.contentApprover").value(false));
        // História 8.9: só o Administrador marca o Aprovador de conteúdo.
        expectProblem(
                this.mvc.perform(
                        put("/api/v1/team/accounts/"
                                        + new ObjectId().toHexString()
                                        + "/content-approver")
                                .header("Authorization", bearer)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"contentApprover\":true}")),
                403,
                "ACCESS_DENIED");
        for (String path :
                new String[] {"/test/roles/admin", "/test/roles/student", "/api/v1/students/me"}) {
            expectProblem(
                    this.mvc.perform(get(path).header("Authorization", bearer)),
                    403,
                    "ACCESS_DENIED");
        }
    }

    /**
     * Conta da equipe desativada ou convidada: a sessão não autentica. Só a desativada ouve {@code
     * ACCOUNT_DEACTIVATED} (história 4.3); a convidada, {@code UNAUTHENTICATED}, como antes.
     */
    @ParameterizedTest
    @ValueSource(strings = {"DEACTIVATED", "INVITED"})
    void aStaffSessionOfAnInactiveAccountIsUnauthenticated(String status) throws Exception {
        String token =
                this.sessions
                        .create(staff(Role.ADMIN, AccountStatus.valueOf(status)), Role.ADMIN)
                        .token();
        for (String path : new String[] {"/test/roles/admin", "/api/v1/staff/me"}) {
            expectProblem(
                    this.mvc.perform(get(path).header("Authorization", "Bearer " + token)),
                    401,
                    status.equals("DEACTIVATED") ? "ACCOUNT_DEACTIVATED" : "UNAUTHENTICATED");
        }
        // Rota pública: segue anônima, sem o 401.
        this.mvc
                .perform(get("/api/v1/meta").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        // Rota não declarada: continua ACCESS_DENIED.
        expectProblem(
                this.mvc.perform(
                        get("/test/undeclared").header("Authorization", "Bearer " + token)),
                401,
                "ACCESS_DENIED");
    }

    @Test
    void aStudentSessionIsForbiddenOnTheStaffProfile() throws Exception {
        RegisteredStudent student =
                this.register.register(
                        new NewStudent(
                                UUID.randomUUID() + "@example.com",
                                "senha123",
                                LocalDate.of(1995, 5, 20),
                                null,
                                "0.1",
                                "0.2"));
        String token = this.sessions.create(student.userId(), student.role()).token();
        expectProblem(
                this.mvc.perform(
                        get("/api/v1/staff/me").header("Authorization", "Bearer " + token)),
                403,
                "ACCESS_DENIED");
        expectProblem(this.mvc.perform(get("/api/v1/staff/me")), 401, "UNAUTHENTICATED");
    }

    @Test
    void methodDeclarationWinsOverTheClass() throws Exception {
        expectProblem(this.mvc.perform(get("/test/method-wins")), 401, "UNAUTHENTICATED");
        this.mvc
                .perform(get("/test/method-wins").with(user("a").roles("ADMIN")))
                .andExpect(status().isOk());
    }
}
