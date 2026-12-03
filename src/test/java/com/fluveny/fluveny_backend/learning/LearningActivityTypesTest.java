package com.fluveny.fluveny_backend.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.ReadingActivity;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSupport;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Todo Tipo registrado tem a sua regra de conclusão, mesmo vazia (história 1.13), e o {@code
 * sinceAppVersion} da tag do App que o renderiza (história 1.20).
 */
class LearningActivityTypesTest {

    /** As entradas {@code choice:<variant>} (história 3.1) não são Tipos: ficam de fora. */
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

    @Test
    void everyTypeOfEpic1IsRenderedSinceTheAppTagV010() {
        assertThat(types())
                .filteredOn(support -> support.sinceAppVersion() != null)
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

    /** História 3.3: a Leitura entra no fim, sem a tag do App, e conclui só com VIEWED. */
    @Test
    void theReadingComesLastWithoutAppVersionAndIsOnlyViewed() {
        List<ActivityTypeSupport> all = new LearningActivityTypes().activityTypes();
        assertThat(all.getLast()).isEqualTo(new ActivityTypeSupport(ReadingActivity.TYPE, null));
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.VIEWED))
                .isTrue();
        assertThat(LearningActivityTypes.allowsCompletion(ReadingActivity.TYPE, Outcome.SKIPPED))
                .isFalse();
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
                        tuple("choice:truefalse", "0.2.0"), tuple("choice:guesswho", "0.2.0"));
        assertThat(ChoiceActivity.variantSupportType("qa")).isNull();
        assertThat(ChoiceActivity.variantSupportType("vocab")).isNull();
        assertThat(ChoiceActivity.variantSupportType(null)).isNull();
    }
}
