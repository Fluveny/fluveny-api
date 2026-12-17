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

    /**
     * Fim do Épico 3: todo Tipo e variante do {@code learning} tem a tag do App que o renderiza; os
     * do Épico 3 têm {@code 0.3.0}.
     */
    @Test
    void everyEntryHasTheAppTagThatRendersIt() {
        List<ActivityTypeSupport> all = new LearningActivityTypes().activityTypes();
        assertThat(all).extracting(ActivityTypeSupport::sinceAppVersion).doesNotContainNull();
        assertThat(all)
                .filteredOn(support -> "0.3.0".equals(support.sinceAppVersion()))
                .extracting(ActivityTypeSupport::type)
                .containsExactly(
                        "avatar",
                        "reading",
                        "swipe",
                        "build",
                        "speech:personalized",
                        "gaps:profile",
                        "choice:personalized",
                        "venn");
    }

    /** História 3.2: o Avatar entra com a tag v0.3.0 do App e conclui só com VIEWED. */
    @Test
    void theAvatarIsRenderedSinceTheAppTagV030AndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(AvatarActivity.TYPE, "0.3.0"));
        assertThat(LearningActivityTypes.allowsCompletion(AvatarActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(AvatarActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /** História 3.3: a Leitura entra com a tag v0.3.0 do App e conclui só com VIEWED. */
    @Test
    void theReadingIsRenderedSinceTheAppTagV030AndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(ReadingActivity.TYPE, "0.3.0"));
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /** História 3.4: o Swipe entra com a tag v0.3.0 do App e conclui só com VIEWED. */
    @Test
    void theSwipeIsRenderedSinceTheAppTagV030AndIsOnlyViewed() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(SwipeActivity.TYPE, "0.3.0"));
        assertThat(LearningActivityTypes.allowsCompletion(SwipeActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(SwipeActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
    }

    /**
     * História 3.5: o Build a Sentence entra com a tag v0.3.0 do App e não se conclui sem Tentativa
     * ({@code 409 COMPLETION_NOT_ALLOWED}).
     */
    @Test
    void theBuildIsRenderedSinceTheAppTagV030AndHasNoCompletion() {
        assertThat(types()).contains(new ActivityTypeSupport(BuildActivity.TYPE, "0.3.0"));
        for (Outcome outcome : Outcome.values()) {
            assertThat(LearningActivityTypes.allowsCompletion(BuildActivity.TYPE, outcome))
                    .isFalse();
        }
    }

    /**
     * História 3.1: V/F e Guess Who têm entrada própria, com a tag v0.2.0 do App que os renderiza;
     * Q&A e Vocab Mode dependem só de {@code choice}. As entradas de variante do Épico 3 têm a tag
     * v0.3.0.
     */
    @Test
    void variantsHaveTheirOwnEntryWithTheAppTagThatRendersThem() {
        assertThat(new LearningActivityTypes().activityTypes())
                .filteredOn(support -> support.type().contains(":"))
                .extracting(ActivityTypeSupport::type, ActivityTypeSupport::sinceAppVersion)
                .containsExactly(
                        tuple("choice:truefalse", "0.2.0"),
                        tuple("choice:guesswho", "0.2.0"),
                        tuple("speech:personalized", "0.3.0"),
                        tuple("gaps:profile", "0.3.0"),
                        tuple("choice:personalized", "0.3.0"),
                        tuple("media:remote", "0.4.0"));
        assertThat(ChoiceActivity.variantSupportType("qa")).isNull();
        assertThat(ChoiceActivity.variantSupportType("vocab")).isNull();
        assertThat(ChoiceActivity.variantSupportType(null)).isNull();
    }

    /**
     * História 3.6: a Fala com {@code personalized}, {@code listener} ou {@code expressions} tem a
     * entrada {@code speech:personalized}, com a tag v0.3.0 do App que a renderiza.
     */
    @Test
    void thePersonalizedSpeechHasItsEntrySinceTheAppTagV030() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(
                        new ActivityTypeSupport(SpeechActivity.PERSONALIZED_SUPPORT_TYPE, "0.3.0"));
        assertThat(SpeechActivity.PERSONALIZED_SUPPORT_TYPE).isEqualTo("speech:personalized");
        assertThat(SpeechActivity.PERSONALIZED_FIELDS)
                .containsExactly("personalized", "listener", "expressions");
    }

    /**
     * História 3.7: a Lacuna com {@code profile} ou {@code personalized} (e o Extra Help da
     * Resposta Livre com {@code personalized}) tem a entrada {@code gaps:profile}, com a tag v0.3.0
     * do App que a renderiza.
     */
    @Test
    void theProfileGapsHaveTheirEntrySinceTheAppTagV030() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(new ActivityTypeSupport(GapsActivity.PROFILE_SUPPORT_TYPE, "0.3.0"));
        assertThat(GapsActivity.PROFILE_SUPPORT_TYPE).isEqualTo("gaps:profile");
    }

    /**
     * História 3.8: a Escolha com item {@code personalized} (corrigida pelo gosto do Swipe) tem a
     * entrada {@code choice:personalized}, com a tag v0.3.0 do App.
     */
    @Test
    void thePersonalizedChoiceHasItsEntrySinceTheAppTagV030() {
        assertThat(new LearningActivityTypes().activityTypes())
                .contains(
                        new ActivityTypeSupport(ChoiceActivity.PERSONALIZED_SUPPORT_TYPE, "0.3.0"));
        assertThat(ChoiceActivity.PERSONALIZED_SUPPORT_TYPE).isEqualTo("choice:personalized");
    }

    /**
     * História 3.11: o Diagrama de Venn entra no fim, com a tag v0.3.0 do App, e não se conclui sem
     * Tentativa ({@code 409 COMPLETION_NOT_ALLOWED}).
     */
    @Test
    void theVennComesLastSinceTheAppTagV030AndHasNoCompletion() {
        List<ActivityTypeSupport> all = new LearningActivityTypes().activityTypes();
        assertThat(all.get(all.size() - 2))
                .isEqualTo(new ActivityTypeSupport(VennActivity.TYPE, "0.3.0"));
        for (Outcome outcome : Outcome.values()) {
            assertThat(LearningActivityTypes.allowsCompletion(VennActivity.TYPE, outcome))
                    .isFalse();
        }
    }

    /**
     * História 8.6: a imagem enviada pelo Painel tem a entrada {@code media:remote}, a última, com
     * a tag v0.4.0 do App que a renderiza (a da 8.6b).
     */
    @Test
    void theRemoteImageHasItsEntrySinceTheAppTagV040() {
        assertThat(new LearningActivityTypes().activityTypes().getLast())
                .isEqualTo(new ActivityTypeSupport("media:remote", "0.4.0"));
    }
}
