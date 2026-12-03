package com.fluveny.fluveny_backend.learning.student;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.account.ProfileChange;
import com.fluveny.fluveny_backend.account.StudentLikes;
import com.fluveny.fluveny_backend.account.StudentLikes.Preference;
import com.fluveny.fluveny_backend.account.StudentProfiles;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Os gostos do Swipe gravados no perfil (história 3.4, FR-21, AD-8), sem Mongo: o {@code PUT
 * /students/me/swipe-choices} e a conclusão {@code VIEWED} à parte. O Swipe da fixture de
 * fidelidade ({@code swipe-activity-full.json}, cinco cartões) entra no fim do Estágio 1 da fixture
 * {@code valid}; o {@code s2-swipe-drinks} (só coffee e tea), no fim do Estágio 2.
 */
class SwipeChoicesTest extends StudentLearningTestSupport {

    static final String CHOICES = BASE + "/swipe-choices";

    static final String SWIPE = "s3-swipe";

    static final String DRINKS = "s2-swipe-drinks";

    @Autowired StudentProfiles profiles;

    @BeforeEach
    void publishTheSwipes() throws Exception {
        ObjectNode bundle = validBundle();
        try (InputStream in =
                SwipeChoicesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/swipe-activity-full.json")) {
            ((ArrayNode) bundle.at("/stages/0/activities")).add(MAPPER.readTree(in));
        }
        try (InputStream in =
                SwipeChoicesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/swipe-activity-minimal.json")) {
            ObjectNode minimal = (ObjectNode) MAPPER.readTree(in);
            minimal.put("activityKey", DRINKS);
            ((ArrayNode) bundle.at("/stages/1/activities")).add(minimal);
        }
        this.versionId = publish(bundle);
    }

    private ResultActions choose(ObjectNode body) throws Exception {
        return choose(body, this.token);
    }

    private ResultActions choose(ObjectNode body, String token) throws Exception {
        var request = put(CHOICES).contentType(MediaType.APPLICATION_JSON).content(body.toString());
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return this.mvc.perform(request);
    }

    private ObjectNode body(String activityKey, String... pairs) {
        ObjectNode body =
                MAPPER.createObjectNode()
                        .put("versionId", this.versionId)
                        .put("activityKey", activityKey);
        ObjectNode choices = body.putObject("choices");
        for (int i = 0; i < pairs.length; i += 2) {
            choices.put(pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private ObjectNode all() {
        return body(
                SWIPE,
                "coffee",
                "like",
                "tea",
                "dislike",
                "cake",
                "like",
                "orangeJuice",
                "dislike",
                "sandwich",
                "like");
    }

    private StudentLikes likes() {
        return this.accounts.users.get(this.userId).likes();
    }

    @Test
    void theFiveChoicesGoToTheProfileAndViewedCompletesWithoutXp() throws Exception {
        choose(all()).andExpect(status().isNoContent()).andExpect(content().string(""));
        this.mvc
                .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likes.length()").value(5))
                .andExpect(jsonPath("$.data.likes.coffee").value("like"))
                .andExpect(jsonPath("$.data.likes.tea").value("dislike"))
                .andExpect(jsonPath("$.data.likes.cake").value("like"))
                .andExpect(jsonPath("$.data.likes.orangeJuice").value("dislike"))
                .andExpect(jsonPath("$.data.likes.sandwich").value("like"))
                .andExpect(jsonPath("$.data.name").value("Ana Secreta"));
        // A gravação não conclui: a conclusão é VIEWED, pela rota de sempre.
        assertThat(this.learning.results).isEmpty();
        send(COMPLETIONS, completion(SWIPE, "VIEWED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VIEWED"))
                .andExpect(jsonPath("$.data.xpAwarded").value(0));
        assertThat(this.learning.results.values())
                .singleElement()
                .satisfies(result -> {
                    assertThat(result.activityKey()).isEqualTo(SWIPE);
                    assertThat(result.activityType()).isEqualTo("swipe");
                    assertThat(result.outcome()).isEqualTo(Outcome.VIEWED);
                    assertThat(result.xpAwarded()).isZero();
                });
    }

    @Test
    void withoutChoicesTheProfileHasNoLikes() throws Exception {
        this.mvc
                .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likes").doesNotExist());
    }

    /** Merge por item: o Swipe com coffee e tea troca só esses dois; cake e os outros ficam. */
    @Test
    void aSwipeWithTwoItemsKeepsTheOtherChoices() throws Exception {
        choose(all()).andExpect(status().isNoContent());
        choose(body(DRINKS, "coffee", "dislike", "tea", "like")).andExpect(status().isNoContent());
        assertThat(likes().items())
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(
                                "coffee", Preference.DISLIKE,
                                "tea", Preference.LIKE,
                                "cake", Preference.LIKE,
                                "orangeJuice", Preference.DISLIKE,
                                "sandwich", Preference.LIKE));
    }

    @Test
    void aValueOutOfLikeAndDislikeIs400() throws Exception {
        ObjectNode love = all();
        ((ObjectNode) love.get("choices")).put("coffee", "love");
        expectProblem(choose(love), 400, "VALIDATION_FAILED");
        ObjectNode upper = all();
        ((ObjectNode) upper.get("choices")).put("coffee", "LIKE");
        expectProblem(choose(upper), 400, "VALIDATION_FAILED");
        ObjectNode none = all();
        ((ObjectNode) none.get("choices")).putNull("coffee");
        expectProblem(choose(none), 400, "VALIDATION_FAILED");
        assertThat(likes()).isNull();
    }

    /** Chave fora do formato do itemKey: 400 na leitura, sem ecoar a chave no problema. */
    @ParameterizedTest
    @ValueSource(strings = {"orange-juice", "<script>", "Coffee"})
    void anItemKeyOutOfTheFormatIs400WithoutEchoingIt(String itemKey) throws Exception {
        ObjectNode body = all();
        ((ObjectNode) body.get("choices")).put(itemKey, "like");
        String problem =
                expectProblem(choose(body), 400, "VALIDATION_FAILED")
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(problem).doesNotContain(itemKey);
        ObjectNode tooLong = all();
        ((ObjectNode) tooLong.get("choices")).put("a".repeat(41), "like");
        expectProblem(choose(tooLong), 400, "VALIDATION_FAILED");
        assertThat(likes()).isNull();
    }

    @Test
    void anItemTheSwipeDoesNotHaveIs400() throws Exception {
        expectProblem(
                        choose(body(DRINKS, "coffee", "like", "tea", "like", "cake", "like")),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("choices.cake"));
        assertThat(likes()).isNull();
    }

    @Test
    void aMissingItemIs400() throws Exception {
        ObjectNode four = all();
        ((ObjectNode) four.get("choices")).remove("sandwich");
        expectProblem(choose(four), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("choices.sandwich"));
        expectProblem(choose(body(DRINKS)), 400, "VALIDATION_FAILED");
        assertThat(likes()).isNull();
    }

    @Test
    void anActivityThatIsNotASwipeOrDoesNotExistIs400() throws Exception {
        expectProblem(choose(body(DIALOGUE, "coffee", "like")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("activityKey"));
        expectProblem(choose(body("s1-nao-existe", "coffee", "like")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("activityKey"));
        assertThat(likes()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"extra", "noVersion", "noChoices", "notAnObject"})
    void anInvalidBodyIs400(String kind) throws Exception {
        ObjectNode body = all();
        switch (kind) {
            case "extra" -> body.put("menu", "Your menu");
            case "noVersion" -> body.remove("versionId");
            case "noChoices" -> body.remove("choices");
            default -> body.putArray("choices").add("coffee");
        }
        expectProblem(choose(body), 400, "VALIDATION_FAILED");
        assertThat(likes()).isNull();
    }

    @Test
    void withoutSessionIs401() throws Exception {
        expectProblem(choose(all(), null), 401, "UNAUTHENTICATED");
        assertThat(likes()).isNull();
    }

    /** A porta única de {@code account} confere o {@code itemKey}, mesmo fora da rota. */
    @ParameterizedTest
    @ValueSource(strings = {"orange-juice", "Coffee", "likes.coffee", "$coffee"})
    void theProfilePortRejectsAnItemKeyOutOfTheFormat(String itemKey) {
        assertThatThrownBy(() ->
                        this.profiles.updateProfile(
                                this.userId,
                                ProfileChange.likes(
                                        new StudentLikes(Map.of(itemKey, Preference.LIKE)))))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VALIDATION_FAILED"));
        assertThat(likes()).isNull();
    }

    /** Os gostos só entram pelo Swipe: a Conta ({@code PATCH /students/me}) não os aceita. */
    @Test
    void theAccountPatchDoesNotTakeTheLikes() throws Exception {
        ObjectNode patch = MAPPER.createObjectNode();
        patch.putObject("likes").put("coffee", "like");
        expectProblem(
                this.mvc.perform(
                        patch(BASE)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(patch.toString())),
                400,
                "VALIDATION_FAILED");
        assertThat(likes()).isNull();
    }

    @Test
    void theSwipeChoicesCountInTheStudentWriteLimit() throws Exception {
        // O PUT divide o contador de escritas do Aluno com Tentativas, conclusões e eventos.
        for (int i = 0; i < 60; i++) {
            choose(all()).andExpect(status().isNoContent());
        }
        expectProblem(choose(all()), 429, "TOO_MANY_REQUESTS")
                .andExpect(header().exists("Retry-After"));
        expectProblem(send(COMPLETIONS, completion(SWIPE, "VIEWED")), 429, "TOO_MANY_REQUESTS");
    }
}
