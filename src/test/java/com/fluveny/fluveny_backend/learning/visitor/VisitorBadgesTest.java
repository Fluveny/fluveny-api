package com.fluveny.fluveny_backend.learning.visitor;

import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.FIRST_WORDS;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.FLAWLESS;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.HELP_SEEKER;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.SHARP_MIND;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.STAGE_ONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.content.BadgeCatalogFixture;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Os Badges novos do Visitante (história 3.16): {@code newBadges} só na resposta que gravou a
 * primeira do aparelho, avaliado com as regras do Aluno sobre as primeiras do aparelho, sem gravar
 * Badge. Mesmo contexto do {@link VisitorAttemptsTest} ({@code visitor_attempts} e conteúdo em
 * memória). A fixture publicada soma ao {@code campus-explorer} o catálogo do {@link
 * BadgeCatalogFixture}, com o Estágio 1 {@code s1-meet-alex}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(VisitorAttemptsTest.InMemoryContent.class)
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false"
        })
class VisitorBadgesTest {

    private static final String ATTEMPTS = "/api/v1/visitor/attempts";

    private static final String REVEAL = ATTEMPTS + "/reveal";

    private static final String COMPLETIONS = "/api/v1/visitor/completions";

    private static final String SPEECH = "s1-your-turn";

    private static final String FREE = "s1-about-you";

    private static final String GRAMMAR = "s1-grammar-time";

    /** As Atividades do Estágio 1 da fixture que o Visitante conclui sem correção. */
    private static final List<String> VIEWED =
            List.of("s1-hi-alex", "s1-greeting-cards", "s1-nice-to-meet-you", FREE, GRAMMAR);

    /** As corrigidas do Estágio 1 da fixture. */
    private static final List<String> GRADED =
            List.of("s1-greetings", SPEECH, "s1-speech-bubbles", "s1-gaps-bank", "s1-gaps-typed");

    /** Começa longe dos IPs do {@link VisitorAttemptsTest}, que divide o contexto. */
    private static final AtomicInteger IPS = new AtomicInteger(200_000);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired private MockMvc mvc;

    @Autowired private PublishUnitVersion publisher;

    @Autowired private VisitorAttemptsTest.InMemoryContent content;

    private String versionId;

    private UUID deviceId;

    private String remoteAddr;

    @BeforeEach
    void publish() throws Exception {
        this.content.clear();
        this.versionId =
                publish(BadgeCatalogFixture.withSpineCatalog(VisitorAttemptsTest.validBundle()));
        this.deviceId = UUID.randomUUID();
        int ip = IPS.incrementAndGet();
        this.remoteAddr = "10." + ((ip >> 16) & 255) + "." + ((ip >> 8) & 255) + "." + (ip & 255);
    }

    private String publish(JsonNode bundle) {
        return this.publisher.publish("unit-1", bundle, true, TypeCheck.SKIP).versionId();
    }

    private ObjectNode choice(String... pairs) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("attemptId", UUID.randomUUID().toString());
        body.put("deviceId", this.deviceId.toString());
        body.put("versionId", this.versionId);
        body.put("activityKey", "s1-greetings");
        body.put("type", "choice");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "choice");
        ArrayNode items = answer.putArray("items");
        for (int i = 0; i < pairs.length; i += 2) {
            items.addObject().put("itemKey", pairs[i]).put("optionKey", pairs[i + 1]);
        }
        body.put("studyTimeMs", 1200);
        return body;
    }

    private ObjectNode allRight() {
        return choice("s1-greetings-hello", "nice-to-meet-you-too", "s1-greetings-pronoun", "yes");
    }

    private ObjectNode halfRight() {
        return choice("s1-greetings-hello", "goodbye", "s1-greetings-pronoun", "yes");
    }

    private ObjectNode speech(String transcript) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("attemptId", UUID.randomUUID().toString());
        body.put("deviceId", this.deviceId.toString());
        body.put("versionId", this.versionId);
        body.put("activityKey", SPEECH);
        body.put("type", "speech");
        body.putObject("answer").put("type", "speech").put("transcript", transcript);
        body.put("studyTimeMs", 3000);
        return body;
    }

    private ObjectNode extraHelp() {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("attemptId", UUID.randomUUID().toString());
        body.put("deviceId", this.deviceId.toString());
        body.put("versionId", this.versionId);
        body.put("activityKey", FREE);
        body.put("type", "free");
        ObjectNode answer = body.putObject("answer");
        answer.put("type", "free");
        ArrayNode items = answer.putArray("items");
        items.addObject().put("itemKey", "s1-about-you-im").put("value", "Ana");
        items.addObject().put("itemKey", "s1-about-you-meet").put("value", "you");
        body.put("studyTimeMs", 5000);
        return body;
    }

    private ObjectNode completion(String activityKey, String outcome) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("attemptId", UUID.randomUUID().toString());
        body.put("deviceId", this.deviceId.toString());
        body.put("versionId", this.versionId);
        body.put("activityKey", activityKey);
        body.put("outcome", outcome);
        body.put("studyTimeMs", 800);
        return body;
    }

    private ResultActions send(String path, JsonNode body) throws Exception {
        return this.mvc.perform(
                post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString())
                        .with(request -> {
                            request.setRemoteAddr(this.remoteAddr);
                            return request;
                        }));
    }

    /** As {@code badgeKey}s de {@code newBadges}, na ordem; vazia se o campo está ausente. */
    private static List<String> newBadges(ResultActions result) throws Exception {
        JsonNode body =
                MAPPER.readTree(
                        result.andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString(StandardCharsets.UTF_8));
        JsonNode badges = body.at("/data/newBadges");
        List<String> keys = new ArrayList<>();
        if (!badges.isMissingNode()) {
            assertThat(badges.isArray() && !badges.isEmpty())
                    .as("newBadges vazio vira ausente")
                    .isTrue();
            badges.forEach(badge -> keys.add(badge.get("badgeKey").asString()));
        }
        return keys;
    }

    /** Grava direto no {@code visitor_attempts} em memória a primeira do aparelho. */
    private void stored(String activityKey, Outcome outcome, int resultPct) {
        Instant now = Instant.parse("2026-11-16T12:00:00Z");
        FirstAttempt first =
                new FirstAttempt(
                        this.deviceId,
                        activityKey,
                        UUID.randomUUID(),
                        this.versionId,
                        outcome,
                        resultPct,
                        0,
                        1000,
                        UUID.randomUUID(),
                        now,
                        "v1.payload.hmac",
                        now,
                        false);
        this.content.attempts.put(
                VisitorAttemptsTest.InMemoryContent.key(this.deviceId, activityKey), first);
    }

    /** Todas as primeiras do Estágio 1 menos {@code last}: as corrigidas com Acerto. */
    private void storedStageOneExcept(String last, Map<String, Outcome> overrides) {
        for (String key : GRADED) {
            if (!key.equals(last)) {
                Outcome outcome = overrides.getOrDefault(key, Outcome.GRADED);
                stored(key, outcome, outcome == Outcome.GRADED ? 100 : 0);
            }
        }
        for (String key : VIEWED) {
            if (!key.equals(last)) {
                stored(key, Outcome.VIEWED, 0);
            }
        }
    }

    @Test
    void theFirstHitCarriesTheFirstTryBadgeWithTheCatalogText() throws Exception {
        send(ATTEMPTS, allRight())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receipt").exists())
                .andExpect(jsonPath("$.data.newBadges.length()").value(1))
                .andExpect(jsonPath("$.data.newBadges[0].badgeKey").value(SHARP_MIND))
                .andExpect(jsonPath("$.data.newBadges[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.newBadges[0].name").value("Sharp Mind"))
                .andExpect(jsonPath("$.data.newBadges[0].mediaKey").value("badge-campus-explorer"))
                .andExpect(
                        jsonPath("$.data.newBadges[0].criteria")
                                .value("Get an activity right on the first try."));
    }

    @Test
    void resendingTheFirstOrTryingAgainHasNoNewBadges() throws Exception {
        ObjectNode first = allRight();
        assertThat(newBadges(send(ATTEMPTS, first))).containsExactly(SHARP_MIND);
        assertThat(newBadges(send(ATTEMPTS, first))).isEmpty();
        assertThat(newBadges(send(ATTEMPTS, allRight()))).isEmpty();
    }

    @Test
    void aMissFirstAndAHitLaterHasNoNewBadges() throws Exception {
        assertThat(newBadges(send(ATTEMPTS, halfRight()))).isEmpty();
        assertThat(newBadges(send(ATTEMPTS, allRight()))).isEmpty();
    }

    @Test
    void withoutADeviceThereAreNoNewBadges() throws Exception {
        ObjectNode attempt = allRight();
        attempt.remove("deviceId");
        assertThat(newBadges(send(ATTEMPTS, attempt))).isEmpty();
        assertThat(this.content.attempts).isEmpty();
    }

    @Test
    void revealingTheAnswerHasNoNewBadges() throws Exception {
        assertThat(newBadges(send(ATTEMPTS, halfRight()))).isEmpty();
        assertThat(newBadges(send(REVEAL, halfRight()))).isEmpty();
    }

    @Test
    void closingStageOneWithoutErrorsCarriesTheStageAndTheFlawlessBadges() throws Exception {
        storedStageOneExcept(GRAMMAR, Map.of());
        assertThat(newBadges(send(COMPLETIONS, completion(GRAMMAR, "VIEWED"))))
                .containsExactly(STAGE_ONE, FLAWLESS);
    }

    @Test
    void closingStageOneWithAnAttemptCarriesTheAttemptsBadgesInCatalogOrder() throws Exception {
        storedStageOneExcept("s1-greetings", Map.of());
        assertThat(newBadges(send(ATTEMPTS, allRight())))
                .containsExactly(STAGE_ONE, FLAWLESS)
                .as("sharp-mind já valia antes, pelas outras corrigidas")
                .doesNotContain(SHARP_MIND);
    }

    @Test
    void closingStageOneWithAMissHasTheStageBadgeOnly() throws Exception {
        storedStageOneExcept("s1-greetings", Map.of());
        assertThat(newBadges(send(ATTEMPTS, halfRight()))).containsExactly(STAGE_ONE);
    }

    @Test
    void closingStageOneBySkippingTheSpeechHasTheStageBadgeOnly() throws Exception {
        storedStageOneExcept(SPEECH, Map.of());
        assertThat(newBadges(send(COMPLETIONS, completion(SPEECH, "SKIPPED"))))
                .containsExactly(STAGE_ONE);
    }

    @Test
    void aSkippedActivityEarlierKeepsTheFlawlessBadgeOut() throws Exception {
        storedStageOneExcept(GRAMMAR, Map.of(SPEECH, Outcome.SKIPPED));
        assertThat(newBadges(send(COMPLETIONS, completion(GRAMMAR, "VIEWED"))))
                .containsExactly(STAGE_ONE);
    }

    @Test
    void skippingTheSpeechIsNotAnAnsweredSpeech() throws Exception {
        assertThat(newBadges(send(COMPLETIONS, completion(SPEECH, "SKIPPED")))).isEmpty();
    }

    @Test
    void aWrongSpeechIsAnAnsweredSpeech() throws Exception {
        assertThat(newBadges(send(ATTEMPTS, speech("goodbye")))).containsExactly(FIRST_WORDS);
    }

    @Test
    void theFirstExtraHelpCarriesTheHelpBadge() throws Exception {
        assertThat(newBadges(send(ATTEMPTS, extraHelp()))).contains(HELP_SEEKER);
    }

    @Test
    void theUnitBadgeNeverGoesToTheVisitor() throws Exception {
        // Só o campus-explorer no catálogo, e as primeiras do aparelho cobrem a Unidade inteira
        // (o Estágio 2 gravado direto): mesmo assim, nada vai ao Visitante.
        this.versionId = publish(VisitorAttemptsTest.validBundle());
        stored("s2-flags", Outcome.GRADED, 100);
        storedStageOneExcept(GRAMMAR, Map.of());
        assertThat(newBadges(send(COMPLETIONS, completion(GRAMMAR, "VIEWED")))).isEmpty();
    }

    @Test
    void aFailingEvaluationAnswersWithoutNewBadges() throws Exception {
        this.content.failBadgeReads = true;
        send(ATTEMPTS, allRight())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(100))
                .andExpect(jsonPath("$.data.receipt").exists())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        assertThat(this.content.attempts).hasSize(1);
    }
}
