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
import com.fluveny.fluveny_backend.account.StudentAvatar;
import com.fluveny.fluveny_backend.account.StudentProfiles;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.io.InputStream;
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
 * As escolhas do Avatar gravadas no perfil (história 3.2, FR-21, AD-8), sem Mongo: o {@code PUT
 * /students/me/avatar-choices} e a conclusão {@code VIEWED} à parte. O Avatar da fixture de
 * fidelidade ({@code avatar-activity-full.json}, as quatro features) entra no fim do Estágio 1 da
 * fixture {@code valid}; o {@code s2-avatar-hair} (só o cabelo), no fim do Estágio 2.
 */
class AvatarChoicesTest extends StudentLearningTestSupport {

    static final String CHOICES = BASE + "/avatar-choices";

    static final String AVATAR = "s2-avatar";

    static final String HAIR_ONLY = "s2-avatar-hair";

    @Autowired StudentProfiles profiles;

    @BeforeEach
    void publishTheAvatars() throws Exception {
        ObjectNode bundle = validBundle();
        ObjectNode full;
        try (InputStream in =
                AvatarChoicesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/avatar-activity-full.json")) {
            full = (ObjectNode) MAPPER.readTree(in);
        }
        ((ArrayNode) bundle.at("/stages/0/activities")).add(full);
        try (InputStream in =
                AvatarChoicesTest.class.getResourceAsStream(
                        "/content-fixtures/activities/avatar-activity-minimal.json")) {
            ObjectNode minimal = (ObjectNode) MAPPER.readTree(in);
            minimal.put("activityKey", HAIR_ONLY);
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

    private ObjectNode body(String activityKey) {
        return MAPPER.createObjectNode()
                .put("versionId", this.versionId)
                .put("activityKey", activityKey);
    }

    private ObjectNode all() {
        return body(AVATAR)
                .put("skinTone", "light brown")
                .put("height", "medium height")
                .put("hair", "curly")
                .put("eyes", "green");
    }

    private StudentAvatar avatar() {
        return this.accounts.users.get(this.userId).avatar();
    }

    @Test
    void theFourChoicesGoToTheProfileAndViewedCompletesWithoutXp() throws Exception {
        choose(all()).andExpect(status().isNoContent()).andExpect(content().string(""));
        this.mvc
                .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.skinTone").value("light brown"))
                .andExpect(jsonPath("$.data.avatar.height").value("medium height"))
                .andExpect(jsonPath("$.data.avatar.hair").value("curly"))
                .andExpect(jsonPath("$.data.avatar.eyes").value("green"))
                .andExpect(jsonPath("$.data.name").value("Ana Secreta"));
        // A gravação não conclui: a conclusão é VIEWED, pela rota de sempre.
        assertThat(this.learning.results).isEmpty();
        send(COMPLETIONS, completion(AVATAR, "VIEWED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VIEWED"))
                .andExpect(jsonPath("$.data.xpAwarded").value(0));
        assertThat(this.learning.results.values())
                .singleElement()
                .satisfies(result -> {
                    assertThat(result.activityKey()).isEqualTo(AVATAR);
                    assertThat(result.activityType()).isEqualTo("avatar");
                    assertThat(result.outcome()).isEqualTo(Outcome.VIEWED);
                    assertThat(result.xpAwarded()).isZero();
                });
    }

    @Test
    void withoutChoicesTheProfileHasNoAvatar() throws Exception {
        this.mvc
                .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar").doesNotExist());
    }

    @Test
    void anAvatarWithOnlyTheHairKeepsTheOtherChoices() throws Exception {
        choose(all()).andExpect(status().isNoContent());
        choose(body(HAIR_ONLY).put("hair", "short and black")).andExpect(status().isNoContent());
        assertThat(avatar())
                .isEqualTo(
                        new StudentAvatar(
                                "light brown", "medium height", "short and black", "green"));
    }

    @Test
    void aValueOutOfTheListIs400() throws Exception {
        expectProblem(choose(all().put("hair", "purple")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("hair"));
        expectProblem(choose(all().put("hair", "Curly")), 400, "VALIDATION_FAILED");
        // O value de outra feature não vale.
        expectProblem(choose(all().put("hair", "green")), 400, "VALIDATION_FAILED");
        assertThat(avatar()).isNull();
    }

    @Test
    void aFieldTheAvatarDoesNotHaveIs400() throws Exception {
        expectProblem(
                        choose(body(HAIR_ONLY).put("hair", "curly").put("eyes", "green")),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("eyes"));
        assertThat(avatar()).isNull();
    }

    @Test
    void aMissingFieldIs400() throws Exception {
        ObjectNode three = all();
        three.remove("eyes");
        expectProblem(choose(three), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("eyes"));
        expectProblem(choose(body(HAIR_ONLY)), 400, "VALIDATION_FAILED");
        assertThat(avatar()).isNull();
    }

    @Test
    void anActivityThatIsNotAnAvatarOrDoesNotExistIs400() throws Exception {
        expectProblem(choose(body(DIALOGUE).put("hair", "curly")), 400, "VALIDATION_FAILED");
        expectProblem(choose(body("s1-nao-existe").put("hair", "curly")), 400, "VALIDATION_FAILED");
        assertThat(avatar()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"extra", "noVersion", "tooLong", "notText"})
    void anInvalidBodyIs400(String kind) throws Exception {
        ObjectNode body = all();
        switch (kind) {
            case "extra" -> body.put("nose", "small");
            case "noVersion" -> body.remove("versionId");
            case "tooLong" -> body.put("hair", "a".repeat(31));
            default -> body.putObject("hair").put("value", "curly");
        }
        expectProblem(choose(body), 400, "VALIDATION_FAILED");
        assertThat(avatar()).isNull();
    }

    @Test
    void withoutSessionIs401() throws Exception {
        expectProblem(choose(all(), null), 401, "UNAUTHENTICATED");
        assertThat(avatar()).isNull();
    }

    /** A porta única de {@code account} confere o formato, mesmo fora da rota. */
    @Test
    void theProfilePortRejectsAValueOutOfTheFormat() {
        assertThatThrownBy(() ->
                        this.profiles.updateProfile(
                                this.userId,
                                new ProfileChange(
                                        null,
                                        null,
                                        null,
                                        new StudentAvatar(null, null, "Curly!", null))))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VALIDATION_FAILED"));
        assertThat(avatar()).isNull();
    }

    /** O avatar só entra pelo Avatar: a Conta ({@code PATCH /students/me}) não o aceita. */
    @Test
    void theAccountPatchDoesNotTakeTheAvatar() throws Exception {
        ObjectNode patch = MAPPER.createObjectNode();
        patch.putObject("avatar").put("hair", "curly");
        expectProblem(
                this.mvc.perform(
                        patch(BASE)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + this.token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(patch.toString())),
                400,
                "VALIDATION_FAILED");
        assertThat(avatar()).isNull();
    }

    @Test
    void theAvatarChoicesCountInTheStudentWriteLimit() throws Exception {
        // O PUT divide o contador de escritas do Aluno com Tentativas, conclusões e eventos.
        for (int i = 0; i < 60; i++) {
            choose(all()).andExpect(status().isNoContent());
        }
        expectProblem(choose(all()), 429, "TOO_MANY_REQUESTS")
                .andExpect(header().exists("Retry-After"));
        expectProblem(send(COMPLETIONS, completion(AVATAR, "VIEWED")), 429, "TOO_MANY_REQUESTS");
    }
}
