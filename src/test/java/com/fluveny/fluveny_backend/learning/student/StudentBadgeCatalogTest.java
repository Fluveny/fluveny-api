package com.fluveny.fluveny_backend.learning.student;

import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.FIRST_WORDS;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.FLAWLESS;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.HELP_SEEKER;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.SHARP_MIND;
import static com.fluveny.fluveny_backend.content.BadgeCatalogFixture.STAGE_ONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.content.BadgeCatalogFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * O catálogo de Badges e a concessão (história 3.15, AD-9, FR-35), sem Mongo: a fixture {@code
 * unit-1} publicada com o {@code campus-explorer} e um Badge de cada regra ({@link
 * BadgeCatalogFixture}). A resposta da tentativa e da conclusão traz os Badges novos, uma vez; a
 * rota {@code /badges} traz o catálogo com o estado de cada um.
 */
class StudentBadgeCatalogTest extends StudentLearningTestSupport {

    private static final String BADGES = BASE + "/badges";

    @BeforeEach
    void publishTheCatalog() throws Exception {
        this.versionId = publish(BadgeCatalogFixture.withSpineCatalog(validBundle()));
    }

    private ResultActions read(String path) throws Exception {
        return this.mvc.perform(get(path).header("Authorization", "Bearer " + this.token));
    }

    private List<String> earnedKeys() {
        synchronized (this.learning.badges) {
            return this.learning.badges.values().stream()
                    .filter(badge -> badge.userId().equals(this.userId))
                    .map(EarnedBadge::badgeKey)
                    .sorted()
                    .toList();
        }
    }

    private static List<String> newBadges(ResultActions result) throws Exception {
        JsonNode badges = json(result).path("data").path("newBadges");
        List<String> keys = new ArrayList<>();
        for (JsonNode badge : badges) {
            keys.add(badge.get("badgeKey").asString());
        }
        return keys;
    }

    private ObjectNode speech(String transcript) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("attemptId", UUID.randomUUID().toString());
        body.put("versionId", this.versionId);
        body.put("activityKey", SPEECH);
        body.put("type", "speech");
        body.putObject("answer").put("type", "speech").put("transcript", transcript);
        body.put("studyTimeMs", 3000);
        return body;
    }

    @Test
    void theFirstRightAttemptReturnsTheNewBadgeOnceAndRepeatsGrantNothing() throws Exception {
        ObjectNode right = allRight();
        ResultActions first = send(ATTEMPTS, right).andExpect(status().isOk());
        assertThat(newBadges(first)).containsExactly(SHARP_MIND);
        first.andExpect(jsonPath("$.data.newBadges[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.newBadges[0].name").value("Sharp Mind"))
                .andExpect(jsonPath("$.data.newBadges[0].mediaKey").value("badge-campus-explorer"))
                .andExpect(jsonPath("$.data.newBadges[0].media").isEmpty())
                .andExpect(
                        jsonPath("$.data.newBadges[0].criteria")
                                .value("Get an activity right on the first try."));

        // Reenvio da mesma Tentativa, refazer e uma Tentativa seguinte: nada novo.
        send(ATTEMPTS, right)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        send(ATTEMPTS, allRight().put("replay", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        read(DASHBOARD).andExpect(jsonPath("$.data.badgeCount").value(1));
        read(DASHBOARD).andExpect(jsonPath("$.data.badgeCount").value(1));
        assertThat(earnedKeys()).containsExactly(SHARP_MIND);
    }

    @Test
    void aWrongFirstTryDoesNotCountAndARightRedoGrantsNothingLater() throws Exception {
        send(ATTEMPTS, halfRight())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        send(ATTEMPTS, allRight().put("replay", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        // A reavaliação da leitura conta o registro (a 1ª, errada), não o refazer.
        read(BADGES).andExpect(jsonPath("$.data.catalog[3].earned").value(false));
        assertThat(earnedKeys()).isEmpty();
    }

    @Test
    void aSkippedSpeechIsNotAnAnsweredSpeech() throws Exception {
        send(COMPLETIONS, completion(SPEECH, "SKIPPED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBadges").doesNotExist());
        assertThat(earnedKeys()).isEmpty();
    }

    @Test
    void anAnsweredSpeechCountsEvenWhenWrong() throws Exception {
        ResultActions result =
                send(ATTEMPTS, speech("something else entirely")).andExpect(status().isOk());
        assertThat(newBadges(result)).containsExactly(FIRST_WORDS);
        assertThat(earnedKeys()).containsExactly(FIRST_WORDS);
    }

    @Test
    void theFirstExtraHelpEarnsHelpSeeker() throws Exception {
        ResultActions result =
                send(ATTEMPTS, extraHelp(FREE_IM, "is", FREE_MEET, "meet"))
                        .andExpect(status().isOk());
        assertThat(newBadges(result)).containsExactly(HELP_SEEKER);
    }

    @Test
    void theCompletionThatEndsTheStageReturnsTheStageBadge() throws Exception {
        storedStageOne(SPEECH);
        ResultActions result =
                send(COMPLETIONS, completion(SPEECH, "SKIPPED")).andExpect(status().isOk());
        // Com a Fala pulada, o Estágio não é sem Erro.
        assertThat(newBadges(result)).containsExactly(STAGE_ONE);
        assertThat(earnedKeys()).containsExactly(STAGE_ONE);
    }

    @Test
    void aStageWithEveryGradedActivityRightIsFlawlessInCatalogOrder() throws Exception {
        storedStageOne("s1-greetings");
        ResultActions result = send(ATTEMPTS, allRight()).andExpect(status().isOk());
        assertThat(newBadges(result)).containsExactly(STAGE_ONE, SHARP_MIND, FLAWLESS);
    }

    @Test
    void aStageWithAWrongFirstTryIsNotFlawless() throws Exception {
        storedStageOne("s1-greetings");
        ResultActions result = send(ATTEMPTS, halfRight()).andExpect(status().isOk());
        assertThat(newBadges(result)).containsExactly(STAGE_ONE);
    }

    @Test
    void theUnitBadgeComesInTheResponseOfTheLastActivity() throws Exception {
        storedStageOne(SPEECH);
        send(COMPLETIONS, completion(SPEECH, "SKIPPED")).andExpect(status().isOk());
        ResultActions result =
                send(ATTEMPTS, attempt("s2-flags", "s2-flags-brazil", "brazil"))
                        .andExpect(status().isOk());
        // O Estágio 2 (só s2-flags, certa) também é sem Erro.
        assertThat(newBadges(result)).containsExactly("campus-explorer", SHARP_MIND, FLAWLESS);
    }

    @Test
    void theBadgesRouteListsTheCatalogWithTheStateOfEachBadge() throws Exception {
        read(BADGES)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badges.length()").value(0))
                .andExpect(jsonPath("$.data.catalog.length()").value(6))
                .andExpect(jsonPath("$.data.catalog[0].badgeKey").value("campus-explorer"))
                .andExpect(jsonPath("$.data.catalog[0].earned").value(false))
                .andExpect(jsonPath("$.data.catalog[0].earnedAt").doesNotExist())
                .andExpect(
                        jsonPath("$.data.catalog[0].criteria")
                                .value("Finish every stage of Unit 1."))
                .andExpect(jsonPath("$.data.catalog[3].badgeKey").value(SHARP_MIND));

        send(ATTEMPTS, allRight()).andExpect(status().isOk());

        read(BADGES)
                .andExpect(jsonPath("$.data.badges.length()").value(1))
                .andExpect(jsonPath("$.data.catalog[3].badgeKey").value(SHARP_MIND))
                .andExpect(jsonPath("$.data.catalog[3].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.catalog[3].name").value("Sharp Mind"))
                .andExpect(jsonPath("$.data.catalog[3].mediaKey").value("badge-campus-explorer"))
                .andExpect(jsonPath("$.data.catalog[3].earned").value(true))
                .andExpect(jsonPath("$.data.catalog[3].earnedAt").value("2026-11-23T12:00:30Z"))
                .andExpect(jsonPath("$.data.catalog[4].earned").value(false));
    }

    @Test
    void aBundledArtHasNoMediaAndARemoteArtComesWithItsUrl() throws Exception {
        read(BADGES).andExpect(jsonPath("$.data.media").isEmpty());
        String url =
                "https://media.example.com/media/unit-1/badge-campus-explorer-0a1b2c3d4e5f.png";
        ObjectNode bundle = BadgeCatalogFixture.withSpineCatalog(validBundle());
        ((ObjectNode) bundle.get("media"))
                .putObject("badge-campus-explorer")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", url)
                .put("alt", "A campus badge.");
        this.versionId = publish(bundle);
        send(ATTEMPTS, allRight()).andExpect(status().isOk());

        read(BADGES)
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.media['badge-campus-explorer'].url").value(url))
                .andExpect(jsonPath("$.data.media['badge-campus-explorer'].alt").doesNotExist());
    }

    /**
     * Badge que sai do catálogo (AD-9; também pelo editor da história 8.7): quem ganhou continua
     * com ele, com nome, arte e critério copiados na concessão.
     */
    @Test
    void aBadgeThatLeavesTheCatalogStaysWithWhoEarnedIt() throws Exception {
        send(ATTEMPTS, allRight()).andExpect(status().isOk());
        ObjectNode bundle = BadgeCatalogFixture.withSpineCatalog(validBundle());
        ArrayNode badges = (ArrayNode) bundle.at("/unit/badges");
        assertThat(badges.get(3).path("badgeKey").asString()).isEqualTo(SHARP_MIND);
        badges.remove(3);
        this.versionId = publish(bundle);

        read(BADGES)
                .andExpect(jsonPath("$.data.badges.length()").value(1))
                .andExpect(jsonPath("$.data.badges[0].badgeKey").value(SHARP_MIND))
                .andExpect(jsonPath("$.data.badges[0].name").value("Sharp Mind"))
                .andExpect(jsonPath("$.data.badges[0].mediaKey").value("badge-campus-explorer"))
                .andExpect(
                        jsonPath("$.data.badges[0].criteria")
                                .value("Get an activity right on the first try."))
                .andExpect(jsonPath("$.data.catalog.length()").value(6))
                .andExpect(jsonPath("$.data.catalog[5].badgeKey").value(SHARP_MIND))
                .andExpect(jsonPath("$.data.catalog[5].earned").value(true));
        read(DASHBOARD).andExpect(jsonPath("$.data.badgeCount").value(1));
    }

    @Test
    void aBadgeAddedInANewVersionIsGrantedOnTheNextReadWhenAlreadyMet() throws Exception {
        this.versionId = publish(validBundle());
        send(ATTEMPTS, allRight()).andExpect(status().isOk());
        assertThat(earnedKeys()).isEmpty();

        this.versionId = publish(BadgeCatalogFixture.withSpineCatalog(validBundle()));
        read(BADGES).andExpect(jsonPath("$.data.catalog[3].earned").value(true));
        assertThat(earnedKeys()).containsExactly(SHARP_MIND);
    }

    @Test
    void anActivityOutsideThePublishedVersionDoesNotCount() throws Exception {
        send(ATTEMPTS, allRight()).andExpect(status().isOk());
        this.learning.badges.clear();
        ObjectNode bundle = BadgeCatalogFixture.withSpineCatalog(validBundle());
        ArrayNode activities = (ArrayNode) bundle.at("/stages/0/activities");
        activities.remove(0);
        this.versionId = publish(bundle);

        read(BADGES).andExpect(jsonPath("$.data.catalog[3].earned").value(false));
        assertThat(earnedKeys()).isEmpty();
    }
}
