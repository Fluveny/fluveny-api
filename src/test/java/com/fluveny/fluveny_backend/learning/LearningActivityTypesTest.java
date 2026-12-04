package com.fluveny.fluveny_backend.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.ReadingActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SwipeActivity;
import com.fluveny.fluveny_backend.content.activity.VennActivity;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSupport;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Todo Tipo registrado tem a sua regra de conclusão, mesmo vazia (história 1.13), e o {@code
 * sinceAppVersion} da tag do App que o renderiza (história 1.20).
 */
class LearningActivityTypesTest {

    /**
     * As entradas {@code choice:<variant>} (história 3.1) e {@code speech:personalized} (história
     * 3.6) não são Tipos: ficam de fora.
     */
    private static List<ActivityTypeSupport> types() {
        return new LearningActivityTypes()
                .activityTypes().stream().filter(support -> !support.type().contains(":")).toList();
    }

    @Test
    void everyRegisteredTypeHasACompletionRule() {
        assertThat(LearningActivityTypes.completionTypes())
                .containsExactlyInAnyOrderElementsOf(
                        types().stream().map(ActivityTypeSupport::type).toList());
    }

    /** Os 9 Tipos do Estágio 1 (histórias 1.11 a 1.19). */
    private static final Set<String> EPIC_1_TYPES =
            Set.of(
                    "choice",
                    "dialogue",
                    "cards",
                    "expression",
                    "speech",
                    "match",
                    "gaps",
                    "free",
                    "grammar");

    @Test
    void everyTypeOfEpic1IsRenderedSinceTheAppTagV010() {
        assertThat(types())
                .filteredOn(support -> EPIC_1_TYPES.contains(support.type()))
                .hasSize(9)
                .extracting(ActivityTypeSupport::sinceAppVersion)
                .containsOnly("0.1.0");
    }

    /** História 3.2: o Avatar entra sem a tag do App e conclui só com VIEWED. */
    @Test
    void theAvatarComesWithoutAppVersionAndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(AvatarActivity.TYPE, null));
        assertThat(LearningActivityTypes.allowsCompletion(AvatarActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(AvatarActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /** História 3.3: a Leitura entra sem a tag do App e conclui só com VIEWED. */
    @Test
    void theReadingComesWithoutAppVersionAndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(ReadingActivity.TYPE, null));
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /** História 3.4: o Swipe entra sem a tag do App e conclui só com VIEWED. */
    @Test
    void theSwipeComesWithoutAppVersionAndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(SwipeActivity.TYPE, null));
        assertThat(LearningActivityTypes.allowsCompletion(SwipeActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(SwipeActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /**
     * História 3.5: o Build a Sentence entra sem a tag do App e não se conclui sem Tentativa
     * ({@code 409 COMPLETION_NOT_ALLOWED}).
     */
    @Test
    void theBuildComesWithoutAppVersionAndHasNoCompletion() {
        assertThat(types()).contains(new ActivityTypeSupport(BuildActivity.TYPE, null));
        for (Outcome outcome : Outcome.values()) {
            assertThat(LearningActivityTypes.allowsCompletion(BuildActivity.TYPE, outcome))
                    .isFalse();
        }
    }

    /**
     * História 3.1: V/F e Guess Who têm entrada própria, sem {@code sinceAppVersion} até a tag do
     * App que os renderiza; Q&A e Vocab Mode dependem só de {@code choice}.
     */
    @Test
    void trueFalseAndGuessWhoHaveTheirOwnEntryWithoutAppVersionYet() {
        assertThat(new LearningActivityTypes().activityTypes())
                .filteredOn(support -> support.type().contains(":"))
                .extracting(ActivityTypeSupport::type, ActivityTypeSupport::sinceAppVersion)
                .containsExactly(
                        tuple("choice:truefalse", "0.2.0"),
                        tuple("choice:guesswho", "0.2.0"),
                        tuple("speech:personalized", null),
                        tuple("gaps:profile", null),
                        tuple("choice:personalized", null));
        assertThat(ChoiceActivity.variantSupportType("qa")).isNull();
        assertThat(ChoiceActivity.variantSupportType("vocab")).isNull();
        assertThat(ChoiceActivity.variantSupportType(null)).isNull();
    }

    /**
     * História 3.6: a Fala com {@code personalized}, {@code listener} ou {@code expressions} tem a
     * entrada {@code speech:personalized}, sem a tag do App que a renderiza.
     */
    @Test
    void thePersonalizedSpeechHasItsEntryWithoutAppVersion() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(SpeechActivity.PERSONALIZED_SUPPORT_TYPE, null));
        assertThat(SpeechActivity.PERSONALIZED_SUPPORT_TYPE).isEqualTo("speech:personalized");
        assertThat(SpeechActivity.PERSONALIZED_FIELDS)
                .containsExactly("personalized", "listener", "expressions");
    }

    /**
     * História 3.7: a Lacuna com {@code profile} ou {@code personalized} (e o Extra Help da
     * Resposta Livre com {@code personalized}) tem a entrada {@code gaps:profile}, sem a tag do App
     * que a renderiza.
     */
    @Test
    void theProfileGapsHaveTheirEntryWithoutAppVersion() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(GapsActivity.PROFILE_SUPPORT_TYPE, null));
        assertThat(GapsActivity.PROFILE_SUPPORT_TYPE).isEqualTo("gaps:profile");
    }

    /**
     * História 3.8: a Escolha com item {@code personalized} (corrigida pelo gosto do Swipe) tem a
     * entrada {@code choice:personalized}, sem a tag do App.
     */
    @Test
    void thePersonalizedChoiceHasItsEntryWithoutAppVersion() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(ChoiceActivity.PERSONALIZED_SUPPORT_TYPE, null));
        assertThat(ChoiceActivity.PERSONALIZED_SUPPORT_TYPE).isEqualTo("choice:personalized");
    }

    /**
     * História 3.11: o Diagrama de Venn entra no fim, sem a tag do App, e não se conclui sem
     * Tentativa ({@code 409 COMPLETION_NOT_ALLOWED}).
     */
    @Test
    void theVennComesLastWithoutAppVersionAndHasNoCompletion() {
        assertThat(new LearningActivityTypes().activityTypes().getLast())
                .isEqualTo(new ActivityTypeSupport(VennActivity.TYPE, null));
        for (Outcome outcome : Outcome.values()) {
            assertThat(LearningActivityTypes.allowsCompletion(VennActivity.TYPE, outcome))
                    .isFalse();
        }
    }
}
