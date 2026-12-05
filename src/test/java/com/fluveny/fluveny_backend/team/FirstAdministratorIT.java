package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.platform.security.OpaqueTokens;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Primeiro Administrador contra o Mongo 8 (história 4.1): a partida cria a conta {@code ADMIN}
 * {@code INVITED} e põe o e-mail {@code HIGH} com o link {@code /definir-senha} no outbox;
 * reiniciar com o link no prazo não manda outro; o token fica só como hash; a definição ativa a
 * conta com a gravação condicional e o consumo atômico sob concorrência; o token de redefinição não
 * vale na rota nova.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(LocalMongoContainer.class)
@TestPropertySource(
        properties = {
            "fluveny.mail.dispatch.enabled=false",
            "fluveny.bootstrap.admin-email=coordenacao@example.com"
        })
class FirstAdministratorIT {

    private static final String EMAIL = "coordenacao@example.com";

    private static final Pattern TOKEN =
            Pattern.compile("definir-senha\\?token=([A-Za-z0-9_-]{43})");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private MockMvc mvc;

    @Autowired private MongoTemplate mongo;

    @Autowired private BootstrapAdministrator runner;

    @BeforeEach
    void clean() {
        for (String collection : List.of("users", "sessions", "one_time_tokens", "mail_outbox")) {
            this.mongo.remove(new Query(), collection);
        }
    }

    /** Uma partida da API: o runner como o Spring o chama. */
    private void start() {
        this.runner.run(new DefaultApplicationArguments());
    }

    private List<Document> all(String collection) {
        List<Document> documents = new ArrayList<>();
        this.mongo
                .getCollection(collection)
                .find()
                .sort(new Document("createdAt", 1))
                .into(documents);
        return documents;
    }

    private Document admin() {
        return this.mongo.getCollection("users").find(new Document("role", "ADMIN")).first();
    }

    private String lastToken() {
        Matcher matcher = TOKEN.matcher(all("mail_outbox").getLast().getString("text"));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private ResultActions setUp(String token, String password) throws Exception {
        return this.mvc.perform(
                post("/api/v1/auth/password-setup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                MAPPER.createObjectNode()
                                        .put("token", token)
                                        .put("password", password)
                                        .toString()));
    }

    @Test
    void theStartQueuesTheLinkAndARestartWithTheLinkValidSendsNothing() throws Exception {
        start();
        start();

        List<Document> users = all("users");
        assertThat(users).hasSize(1);
        Document admin = users.getFirst();
        assertThat(admin.getString("email")).isEqualTo(EMAIL);
        assertThat(admin.getString("role")).isEqualTo("ADMIN");
        assertThat(admin.getString("status")).isEqualTo("INVITED");
        assertThat(admin.get("passwordHash")).isNull();
        assertThat(admin.get("birthDate")).isNull();
        assertThat(admin.get("termsVersion")).isNull();
        assertThat(admin.get("name")).isNull();

        List<Document> mails = all("mail_outbox");
        assertThat(mails).hasSize(1);
        assertThat(mails.getFirst().getString("subject")).isEqualTo("Set your Fluveny password");
        assertThat(mails.getFirst().getString("priority")).isEqualTo("HIGH");
        String token = lastToken();

        List<Document> tokens = all("one_time_tokens");
        assertThat(tokens).hasSize(1);
        assertThat(tokens.getFirst().getString("purpose")).isEqualTo("ACCOUNT_SETUP");
        assertThat(tokens.getFirst().getString("tokenHash")).isEqualTo(OpaqueTokens.hash(token));
        assertThat(tokens.getFirst().toJson()).doesNotContain(token);

        setUp(token, "senhaForte9").andExpect(status().isNoContent());

        Document active = admin();
        assertThat(active.getString("status")).isEqualTo("ACTIVE");
        assertThat(active.getDate("emailVerifiedAt")).isNotNull();
        assertThat(
                        new BCryptPasswordEncoder()
                                .matches("senhaForte9", active.getString("passwordHash")))
                .isTrue();
        assertThat(all("one_time_tokens")).isEmpty();
        setUp(token, "senhaForte9")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));

        // Ativo, nenhuma partida cria ou manda mais nada.
        start();
        assertThat(all("users")).hasSize(1);
        assertThat(all("mail_outbox")).hasSize(1);
    }

    @Test
    void anExpiredLinkOfThePendingInviteIsRenewed() {
        start();
        this.mongo
                .getCollection("one_time_tokens")
                .updateMany(
                        new Document(),
                        new Document(
                                "$set",
                                new Document(
                                        "expiresAt",
                                        new Date(
                                                System.currentTimeMillis()
                                                        - Duration.ofMinutes(1).toMillis()))));

        start();

        assertThat(all("users")).hasSize(1);
        assertThat(all("mail_outbox")).hasSize(2);
        assertThat(all("one_time_tokens")).hasSize(1);
    }

    @Test
    void anEmailOfAStudentCreatesNothing() {
        this.mongo
                .getCollection("users")
                .insertOne(
                        new Document("_id", new ObjectId())
                                .append("email", EMAIL)
                                .append("role", "STUDENT")
                                .append("status", "ACTIVE")
                                .append("birthDate", "1995-05-20")
                                .append("metricsId", java.util.UUID.randomUUID().toString()));

        start();

        assertThat(admin()).isNull();
        assertThat(all("mail_outbox")).isEmpty();
    }

    @Test
    void aPasswordResetTokenIs410OnTheSetupRoute() throws Exception {
        String token = OpaqueTokens.generate();
        this.mongo
                .getCollection("one_time_tokens")
                .insertOne(
                        new Document("tokenHash", OpaqueTokens.hash(token))
                                .append("userId", new ObjectId())
                                .append("purpose", "PASSWORD_RESET")
                                .append("email", "ana@example.com")
                                .append("createdAt", new Date())
                                .append(
                                        "expiresAt",
                                        new Date(
                                                System.currentTimeMillis()
                                                        + Duration.ofHours(1).toMillis())));

        setUp(token, "senhaForte9")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));
        assertThat(all("one_time_tokens")).hasSize(1);
    }

    /** O token é válido, mas a conta mudou depois do link: a guarda do {@code activateInvited}. */
    private void changeAdmin(Document change) {
        this.mongo
                .getCollection("users")
                .updateOne(new Document("role", "ADMIN"), new Document("$set", change));
    }

    @Test
    void aValidLinkOfAnAccountDeactivatedMeanwhileIs410AndNotActivated() throws Exception {
        start();
        String token = lastToken();
        changeAdmin(new Document("status", "DEACTIVATED"));

        setUp(token, "senhaForte9")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));

        Document admin = admin();
        assertThat(admin.getString("status")).isEqualTo("DEACTIVATED");
        assertThat(admin.get("passwordHash")).isNull();
        assertThat(admin.get("emailVerifiedAt")).isNull();
        assertThat(all("one_time_tokens")).isEmpty();
    }

    @Test
    void aValidLinkOfAnAccountWhoseEmailChangedIs410AndNotActivated() throws Exception {
        start();
        String token = lastToken();
        changeAdmin(new Document("email", "outra@example.com"));

        setUp(token, "senhaForte9")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SETUP_LINK_INVALID"));

        Document admin = admin();
        assertThat(admin.getString("status")).isEqualTo("INVITED");
        assertThat(admin.get("passwordHash")).isNull();
        assertThat(admin.get("emailVerifiedAt")).isNull();
        assertThat(all("one_time_tokens")).isEmpty();
    }

    @Test
    void twoSetupsAtOnceActivateOnlyOnce() throws Exception {
        start();
        String token = lastToken();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (String password : List.of("primeira9", "segunda9")) {
                results.add(
                        pool.submit(() -> {
                            go.await();
                            return setUp(token, password).andReturn().getResponse().getStatus();
                        }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(204, 410);
        } finally {
            pool.shutdownNow();
        }
        assertThat(admin().getString("status")).isEqualTo("ACTIVE");
    }
}
