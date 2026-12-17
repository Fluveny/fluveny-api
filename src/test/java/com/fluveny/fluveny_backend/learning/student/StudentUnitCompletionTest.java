package com.fluveny.fluveny_backend.learning.student;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.metrics.EventType;
import com.fluveny.fluveny_backend.metrics.infrastructure.Event;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A conclusão da Unidade e o Badge (história 3.9, AD-9, FR-12): uma linha da matriz da spec por
 * teste, sem Mongo. A fixture {@code unit-1} tem dois Estágios ({@code s1-meet-alex} com dez
 * Atividades e {@code s2-where-from} só com {@code s2-flags}) e o catálogo com o Badge {@code
 * campus-explorer} ({@code UNIT_COMPLETED}).
 */
class StudentUnitCompletionTest extends StudentLearningTestSupport {

    private static final String UNIT_SUMMARY = BASE + "/units/unit-1/summary";

    private static final String BADGES = BASE + "/badges";

    private ResultActions read(String path) throws Exception {
        return this.mvc.perform(get(path).header("Authorization", "Bearer " + this.token));
    }

    private ResultActions dashboard() throws Exception {
        return read(DASHBOARD);
    }

    private UnitProgress.UnitCompletion unitCompletion() {
        return this.learning.unitCompletions.get(this.userId + "|unit-1");
    }

    private List<EarnedBadge> badges() {
        synchronized (this.learning.badges) {
            return List.copyOf(this.learning.badges.values());
        }
    }

    /** O Estágio 1 inteiro, com a Fala pulada (1 pulada na Unidade). */
    private void completeStageOne() throws Exception {
        storedStageOne(SPEECH);
        send(COMPLETIONS, completion(SPEECH, "SKIPPED")).andExpect(status().isOk());
    }

    private ObjectNode flags(String optionKey) {
        return attempt("s2-flags", "s2-flags-brazil", optionKey);
    }

    /** A fixture publicada sem {@code badges[]}, como a versão de homologação de hoje. */
    private String publishWithoutCatalog() {
        ObjectNode bundle;
        try {
            bundle = validBundle();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        ((ObjectNode) bundle.get("unit")).remove("badges");
        ((ObjectNode) bundle.get("media")).remove("badge-campus-explorer");
        return publish(bundle);
    }

    /** A Unit 2 publicada "em breve", sem Estágios. */
    private void publishComingSoonUnitTwo() {
        ObjectNode bundle = MAPPER.createObjectNode();
        bundle.putObject("unit")
                .put("unitKey", "unit-2")
                .put("order", 2)
                .put("schemaVersion", 1)
                .put("title", "Campus life")
                .<ObjectNode>set("stages", MAPPER.createArrayNode())
                .set("usefulExpressions", MAPPER.createArrayNode());
        bundle.putArray("stages");
        bundle.putObject("media");
        this.publisher.publish("unit-2", bundle, true, TypeCheck.SKIP);
    }

    /** A Unit 2 com os mesmos Estágios da fixture, sem catálogo; devolve a versão. */
    private String publishUnitTwoWithStages() throws Exception {
        return publishUnitWithStages("unit-2", 2);
    }

    /** Uma Unidade com os mesmos Estágios da fixture, sem catálogo; devolve a versão. */
    private String publishUnitWithStages(String unitKey, int order) throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.get("unit"))
                .put("unitKey", unitKey)
                .put("order", order)
                .remove("badges");
        ((ObjectNode) bundle.get("media")).remove("badge-campus-explorer");
        return this.publisher.publish(unitKey, bundle, true, TypeCheck.SKIP).versionId();
    }

    /** Um registro {@code VIEWED} direto em {@code activity_results}, noutra Unidade. */
    private void storedIn(String unitKey, String version, String activityKey, String stageKey) {
        this.learning.results.put(
                InMemoryLearning.key(this.userId, unitKey, activityKey),
                new ActivityResult(
                        this.userId,
                        unitKey,
                        activityKey,
                        stageKey,
                        version,
                        "dialogue",
                        java.util.UUID.randomUUID(),
                        com.fluveny.fluveny_backend.learning.grading.Outcome.VIEWED,
                        null,
                        0,
                        100,
                        false,
                        NOW));
    }

    @Test
    void theLastStageCompletesTheUnitOnceWithTheBadgeAndTheEvent() throws Exception {
        completeStageOne();
        assertThat(unitCompletion()).isNull();
        dashboard()
                .andExpect(jsonPath("$.data.badgeCount").value(0))
                .andExpect(jsonPath("$.data.units[0].completed").value(false))
                .andExpect(jsonPath("$.data.units[0].locked").value(false));

        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        assertThat(unitCompletion())
                .isEqualTo(new UnitProgress.UnitCompletion(this.versionId, NOW, 1));
        assertThat(badges())
                .containsExactly(
                        new EarnedBadge(
                                this.userId,
                                "campus-explorer",
                                "unit-1",
                                this.versionId,
                                "Campus Explorer",
                                "badge-campus-explorer",
                                "Finish every stage of Unit 1.",
                                NOW,
                                1,
                                "UNIT_COMPLETED"));
        List<Event> completed = events(EventType.UNIT_COMPLETED);
        assertThat(completed)
                .containsExactly(
                        new Event(
                                EventType.UNIT_COMPLETED,
                                NOW,
                                null,
                                null,
                                null,
                                null,
                                null,
                                this.metricsId.toString(),
                                null));
        assertThat(completed.getFirst().toString())
                .doesNotContain(this.userId, "Ana Secreta", "@example.com");
        dashboard()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badgeCount").value(1))
                .andExpect(jsonPath("$.data.units[0].completed").value(true))
                .andExpect(jsonPath("$.data.units[0].locked").value(false))
                .andExpect(jsonPath("$.data.units[0].stagesCompleted").value(2))
                .andExpect(jsonPath("$.data.units[0].next").doesNotExist());
    }

    /** Painel, resumos e refazer reconciliam de novo: nada novo. */
    @Test
    void reconcilingAgainWritesNothingNew() throws Exception {
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        dashboard().andExpect(status().isOk());
        dashboard().andExpect(status().isOk());
        read(UNIT_SUMMARY).andExpect(status().isOk());
        read(BASE + "/units/unit-1/stages/" + STAGE_2 + "/summary").andExpect(status().isOk());
        send(ATTEMPTS, flags("japan").put("replay", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xpAwarded").value(0));
        send(COMPLETIONS, completion(SPEECH, "SKIPPED").put("replay", true))
                .andExpect(status().isOk());

        assertThat(unitCompletion().completedAt()).isEqualTo(NOW);
        assertThat(badges()).hasSize(1);
        assertThat(events(EventType.UNIT_COMPLETED)).hasSize(1);
        assertThat(events(EventType.STAGE_COMPLETED)).hasSize(2);
    }

    /** 16 leituras do painel ao mesmo tempo, com tudo gravado e nada concluído. */
    @Test
    void simultaneousReconciliationsCompleteTheUnitOnce() throws Exception {
        storedStageOne();
        stored("s2-flags", STAGE_2);
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(
                        pool.submit(() -> {
                            start.await();
                            dashboard().andExpect(status().isOk());
                            return null;
                        }));
            }
            start.countDown();
            for (Future<?> result : results) {
                result.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(unitCompletion()).isNotNull();
        assertThat(badges()).hasSize(1);
        assertThat(events(EventType.UNIT_COMPLETED)).hasSize(1);
    }

    /** O Badge não depende do Resultado: tudo errado ou pulado concede igual. */
    @Test
    void aLowResultEarnsTheBadgeAnyway() throws Exception {
        send(
                        ATTEMPTS,
                        attempt(
                                "s1-greetings",
                                "s1-greetings-hello",
                                "goodbye",
                                "s1-greetings-pronoun",
                                "no"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(0));
        storedStageOne("s1-greetings", SPEECH);
        send(COMPLETIONS, completion(SPEECH, "SKIPPED")).andExpect(status().isOk());
        send(ATTEMPTS, flags("japan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultPct").value(0));

        assertThat(badges())
                .singleElement()
                .satisfies(badge -> {
                    assertThat(badge.badgeKey()).isEqualTo("campus-explorer");
                    assertThat(badge.skippedCount()).isEqualTo(1);
                });
        read(UNIT_SUMMARY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.averageResultPct").value(0))
                .andExpect(jsonPath("$.data.badge.badgeKey").value("campus-explorer"));
    }

    /** A versão sem catálogo (a de homologação hoje) não conclui a Unidade. */
    @Test
    void aVersionWithoutCatalogNeverCompletesTheUnit() throws Exception {
        this.versionId = publishWithoutCatalog();
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        dashboard()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badgeCount").value(0))
                .andExpect(jsonPath("$.data.units[0].stagesCompleted").value(2))
                .andExpect(jsonPath("$.data.units[0].completed").value(false));
        expectProblem(read(UNIT_SUMMARY), 409, "UNIT_NOT_COMPLETED");
        assertThat(unitCompletion()).isNull();
        assertThat(badges()).isEmpty();
        assertThat(events(EventType.UNIT_COMPLETED)).isEmpty();
    }

    /**
     * Uma versão nova com Atividade nova no Estágio 1 não reabre nada: a Unidade segue concluída, o
     * Badge fica, e a Atividade nova é opcional.
     */
    @Test
    void aNewVersionKeepsTheUnitCompletedAndTheBadge() throws Exception {
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.at("/stages/0/activities");
        ObjectNode extra = (ObjectNode) activities.get(1).deepCopy();
        extra.put("activityKey", "s1-hi-again");
        activities.add(extra);
        publish(bundle);

        dashboard()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badgeCount").value(1))
                .andExpect(jsonPath("$.data.units[0].completed").value(true))
                .andExpect(jsonPath("$.data.units[0].stages[0].state").value("COMPLETED"))
                .andExpect(
                        jsonPath("$.data.units[0].stages[0].optionalNext.activityKey")
                                .value("s1-hi-again"));
        read(UNIT_SUMMARY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(this.versionId));
        assertThat(badges()).hasSize(1);
        assertThat(events(EventType.UNIT_COMPLETED)).hasSize(1);
    }

    @Test
    void theUnitSummaryIs409BeforeAndHasTheNumbersAfter() throws Exception {
        expectProblem(read(UNIT_SUMMARY), 409, "UNIT_NOT_COMPLETED");
        // s1-greetings 50% (xp 5, 1200 ms), a Fala pulada (800 ms), oito vistas (100 ms cada).
        send(ATTEMPTS, halfRight()).andExpect(status().isOk());
        storedStageOne("s1-greetings", SPEECH);
        send(COMPLETIONS, completion(SPEECH, "SKIPPED")).andExpect(status().isOk());
        expectProblem(read(UNIT_SUMMARY), 409, "UNIT_NOT_COMPLETED");
        // s2-flags 100% (xp 5, 1200 ms).
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        read(UNIT_SUMMARY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.versionId").value(this.versionId))
                .andExpect(jsonPath("$.data.completedAt").value("2026-11-23T12:00:30Z"))
                .andExpect(jsonPath("$.data.xpAwarded").value(10))
                .andExpect(jsonPath("$.data.averageResultPct").value(75))
                .andExpect(jsonPath("$.data.skippedCount").value(1))
                .andExpect(jsonPath("$.data.studyTimeMs").value(1200 + 800 + 8 * 100 + 1200))
                .andExpect(jsonPath("$.data.badge.badgeKey").value("campus-explorer"))
                .andExpect(jsonPath("$.data.badge.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.badge.name").value("Campus Explorer"))
                .andExpect(jsonPath("$.data.badge.mediaKey").value("badge-campus-explorer"))
                .andExpect(jsonPath("$.data.badge.criteria").value("Finish every stage of Unit 1."))
                .andExpect(jsonPath("$.data.badge.earnedAt").value("2026-11-23T12:00:30Z"))
                // A arte vem no App (bundled): sem URL.
                .andExpect(jsonPath("$.data.media").isEmpty());
    }

    /** História 8.6: com a arte do Badge enviada pelo Painel, o resumo traz a URL dela. */
    @Test
    void theUnitSummaryCarriesTheUrlOfARemoteBadgeArt() throws Exception {
        String url =
                "https://media.example.com/media/unit-1/badge-campus-explorer-0a1b2c3d4e5f.png";
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.get("media"))
                .putObject("badge-campus-explorer")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", url)
                .put("alt", "A campus badge.");
        this.versionId = publish(bundle);
        completeStageOne();
        send(ATTEMPTS, flags("brazil"))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data.newBadges[0].media['badge-campus-explorer'].url")
                                .value(url));

        read(UNIT_SUMMARY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.media['badge-campus-explorer'].url").value(url));
    }

    @Test
    void aUnitOutsideThePublishedVersionIs404AndTheRoutesNeedASession() throws Exception {
        expectProblem(read(BASE + "/units/unit-9/summary"), 404, "NOT_FOUND");
        expectProblem(this.mvc.perform(get(UNIT_SUMMARY)), 401, "UNAUTHENTICATED")
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        expectProblem(this.mvc.perform(get(BADGES)), 401, "UNAUTHENTICATED");
    }

    /** A Unidade "em breve" nunca conclui. */
    @Test
    void aComingSoonUnitNeverCompletes() throws Exception {
        publishComingSoonUnitTwo();
        expectProblem(read(BASE + "/units/unit-2/summary"), 409, "UNIT_NOT_COMPLETED");
        dashboard().andExpect(jsonPath("$.data.units[1].completed").value(false));
    }

    @Test
    void theBadgesRouteListsTheEarnedBadges() throws Exception {
        read(BADGES)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badges.length()").value(0));
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        read(BADGES)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badges.length()").value(1))
                .andExpect(jsonPath("$.data.badges[0].badgeKey").value("campus-explorer"))
                .andExpect(jsonPath("$.data.badges[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.badges[0].name").value("Campus Explorer"))
                .andExpect(jsonPath("$.data.badges[0].mediaKey").value("badge-campus-explorer"))
                .andExpect(
                        jsonPath("$.data.badges[0].criteria")
                                .value("Finish every stage of Unit 1."))
                .andExpect(jsonPath("$.data.badges[0].earnedAt").value("2026-11-23T12:00:30Z"))
                .andExpect(jsonPath("$.data.badges[0].skippedCount").doesNotExist())
                .andExpect(jsonPath("$.data.badges[0].userId").doesNotExist());
    }

    /** A Unit 2 "em breve": travada antes, destravada depois, sempre {@code comingSoon}. */
    @Test
    void unitTwoIsLockedBeforeAndUnlockedAfter() throws Exception {
        publishComingSoonUnitTwo();
        dashboard()
                .andExpect(jsonPath("$.data.units[1].unitKey").value("unit-2"))
                .andExpect(jsonPath("$.data.units[1].comingSoon").value(true))
                .andExpect(jsonPath("$.data.units[1].locked").value(true));
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());

        dashboard()
                .andExpect(jsonPath("$.data.units[0].locked").value(false))
                .andExpect(jsonPath("$.data.units[1].comingSoon").value(true))
                .andExpect(jsonPath("$.data.units[1].locked").value(false))
                .andExpect(jsonPath("$.data.units[1].completed").value(false));
    }

    /**
     * A trava entre Unidades, no servidor: o primeiro Estágio da Unit 2 dá {@code 409 STAGE_LOCKED}
     * até a Unit 1 concluir; no painel, ela fica sem Estágio atual.
     */
    @Test
    void theFirstStageOfTheNextUnitIsLockedUntilThePreviousUnitCompletes() throws Exception {
        String unitTwo = publishUnitTwoWithStages();
        ObjectNode greetings = allRight().put("versionId", unitTwo);
        expectProblem(send(ATTEMPTS, greetings), 409, "STAGE_LOCKED");
        expectProblem(
                send(COMPLETIONS, completion(DIALOGUE, "VIEWED").put("versionId", unitTwo)),
                409,
                "STAGE_LOCKED");
        dashboard()
                .andExpect(jsonPath("$.data.units[1].locked").value(true))
                .andExpect(jsonPath("$.data.units[1].stages[0].state").value("LOCKED"))
                .andExpect(jsonPath("$.data.units[1].next").doesNotExist());
        assertThat(this.learning.results)
                .doesNotContainKey(InMemoryLearning.key(this.userId, "unit-2", "s1-greetings"));

        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        send(ATTEMPTS, allRight().put("versionId", unitTwo)).andExpect(status().isOk());
        dashboard()
                .andExpect(jsonPath("$.data.units[1].locked").value(false))
                .andExpect(jsonPath("$.data.units[1].stages[0].state").value("CURRENT"))
                .andExpect(jsonPath("$.data.units[1].next.activityKey").value(DIALOGUE));
    }

    /** Unidade concluída sem o Badge: a próxima reconciliação concede, sem evento novo. */
    @Test
    void aMissingBadgeIsGrantedOnTheNextReconciliation() throws Exception {
        storedStageOne();
        stored("s2-flags", STAGE_2);
        this.learning.failBadges.set(true);
        dashboard().andExpect(status().isOk()).andExpect(jsonPath("$.data.badgeCount").value(0));
        assertThat(badges()).isEmpty();

        // Sem o rollback do Mongo, a conclusão ficou sem o Badge: o caso que a reaplicação cobre.
        assertThat(unitCompletion()).isNotNull();
        this.learning.failBadges.set(false);
        dashboard()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badgeCount").value(1))
                .andExpect(jsonPath("$.data.units[0].completed").value(true));
        assertThat(badges())
                .singleElement()
                .satisfies(badge -> {
                    assertThat(badge.versionId()).isEqualTo(this.versionId);
                    assertThat(badge.skippedCount()).isZero();
                });
        assertThat(events(EventType.UNIT_COMPLETED)).isEmpty();
    }

    /** Uma falha ao publicar o evento não desfaz a conclusão nem o Badge. */
    @Test
    void aMetricsFailureKeepsTheCompletionAndTheBadge() throws Exception {
        completeStageOne();
        this.accounts.failEvents = true;
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        assertThat(unitCompletion()).isNotNull();
        assertThat(badges()).hasSize(1);
        dashboard().andExpect(jsonPath("$.data.units[0].completed").value(true));
    }

    /** Uma Unidade anterior que nunca concluiria (sem catálogo) não trava a seguinte. */
    @Test
    void aPreviousUnitThatCannotCompleteDoesNotLock() throws Exception {
        this.versionId = publishWithoutCatalog();
        String unitTwo = publishUnitTwoWithStages();
        send(ATTEMPTS, allRight().put("versionId", unitTwo)).andExpect(status().isOk());
        dashboard()
                .andExpect(jsonPath("$.data.units[0].completed").value(false))
                .andExpect(jsonPath("$.data.units[1].locked").value(false))
                .andExpect(jsonPath("$.data.units[1].stages[0].state").value("CURRENT"));
    }

    /**
     * A trava entre Unidades vale para qualquer Estágio não concluído, não só o primeiro: com o
     * Estágio 1 da Unit 2 concluído e a Unit 1 não, o Estágio 2 da Unit 2 dá 409.
     */
    @Test
    void everyUnfinishedStageOfALockedUnitIsLocked() throws Exception {
        String unitTwo = publishUnitTwoWithStages();
        STAGE_1_ACTIVITIES.forEach(key -> storedIn("unit-2", unitTwo, key, STAGE_1));
        this.learning
                .progress
                .computeIfAbsent(
                        this.userId + "|unit-2",
                        key -> new java.util.concurrent.ConcurrentHashMap<>())
                .put(STAGE_1, new UnitProgress.StageCompletion(unitTwo, NOW));
        ObjectNode flagsTwo = flags("brazil").put("versionId", unitTwo);
        expectProblem(send(ATTEMPTS, flagsTwo), 409, "STAGE_LOCKED");
        dashboard()
                .andExpect(jsonPath("$.data.units[1].locked").value(true))
                .andExpect(jsonPath("$.data.units[1].stages[0].state").value("COMPLETED"))
                .andExpect(jsonPath("$.data.units[1].stages[1].state").value("LOCKED"));

        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        send(ATTEMPTS, flags("brazil").put("versionId", unitTwo)).andExpect(status().isOk());
    }

    /**
     * Um {@code badgeKey} trocado numa versão nova não concede um segundo Badge da Unidade; o
     * resumo segue com o Badge ganho.
     */
    @Test
    void aRenamedBadgeKeyDoesNotGrantASecondBadge() throws Exception {
        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.at("/unit/badges/0")).put("badgeKey", "campus-explorer-v2");
        publish(bundle);

        dashboard()
                .andExpect(jsonPath("$.data.badgeCount").value(1))
                .andExpect(jsonPath("$.data.units[0].completed").value(true));
        read(UNIT_SUMMARY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.badge.badgeKey").value("campus-explorer"));
        assertThat(badges())
                .singleElement()
                .extracting(EarnedBadge::badgeKey)
                .isEqualTo("campus-explorer");
    }

    /** Unit 1 (Estágios), Unit 2 "em breve", Unit 3 (Estágios): a Unit 3 segue a Unit 1. */
    @Test
    void aComingSoonUnitInTheMiddleDoesNotBreakTheLock() throws Exception {
        publishComingSoonUnitTwo();
        String unitThree = publishUnitWithStages("unit-3", 3);
        expectProblem(send(ATTEMPTS, allRight().put("versionId", unitThree)), 409, "STAGE_LOCKED");
        dashboard()
                .andExpect(jsonPath("$.data.units[2].unitKey").value("unit-3"))
                .andExpect(jsonPath("$.data.units[1].locked").value(true))
                .andExpect(jsonPath("$.data.units[2].locked").value(true));

        completeStageOne();
        send(ATTEMPTS, flags("brazil")).andExpect(status().isOk());
        send(ATTEMPTS, allRight().put("versionId", unitThree)).andExpect(status().isOk());
        dashboard()
                .andExpect(jsonPath("$.data.units[1].locked").value(false))
                .andExpect(jsonPath("$.data.units[2].locked").value(false));
    }
}
