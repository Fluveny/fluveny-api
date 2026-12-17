package com.fluveny.fluveny_backend.learning;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.CardsActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.DialogueActivity;
import com.fluveny.fluveny_backend.content.activity.ExpressionActivity;
import com.fluveny.fluveny_backend.content.activity.FreeActivity;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.GrammarActivity;
import com.fluveny.fluveny_backend.content.activity.MatchActivity;
import com.fluveny.fluveny_backend.content.activity.ReadingActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SwipeActivity;
import com.fluveny.fluveny_backend.content.activity.VennActivity;
import com.fluveny.fluveny_backend.learning.grading.Outcome;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSource;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSupport;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Os Tipos que o {@code learning} atende, em {@code GET /api/v1/meta} (AD-6, AD-11), e como cada um
 * pode ser concluído sem correção. O {@code sinceAppVersion} é a tag do App que renderiza o Tipo
 * (nulo enquanto ela não existe; os Tipos do Épico 3 têm {@code 0.3.0}). A publicação fora do
 * perfil local recusa o Tipo sem ela ou acima do {@code FLUVENY_MIN_APP_VERSION} do ambiente
 * ({@code 422 UNSUPPORTED_ACTIVITY_TYPE}). As entradas {@code choice:<variant>} (história 3.1)
 * fazem o mesmo para as variantes da Escolha que o App 0.1.0 não renderiza, {@code
 * speech:personalized} (história 3.6) para os campos novos da Fala, {@code gaps:profile} (história
 * 3.7) para a ficha e as respostas personalizadas das lacunas e {@code choice:personalized}
 * (história 3.8) para a Escolha corrigida pelo gosto; elas não são Tipos e não entram em {@link
 * #COMPLETIONS}.
 */
@Component
public class LearningActivityTypes implements ActivityTypeSource {

    /**
     * A tag {@code v0.1.0} do {@code fluveny-app} (história 1.20): a primeira versão do App que
     * renderiza os 9 Tipos do Estágio 1.
     */
    static final String APP_0_1_0 = "0.1.0";

    /**
     * A tag {@code v0.2.0} do {@code fluveny-app} (história 3.1): a primeira versão do App que
     * renderiza as variantes V/F e Guess Who da Escolha.
     */
    static final String APP_0_2_0 = "0.2.0";

    /**
     * A tag {@code v0.3.0} do {@code fluveny-app} (fim do Épico 3): a primeira versão do App que
     * renderiza o Avatar, a Leitura, o Swipe, o Build a Sentence e o Diagrama de Venn, a Fala com
     * escolhas ({@code speech:personalized}), a ficha do perfil das Lacunas ({@code gaps:profile})
     * e a Escolha corrigida pelo gosto ({@code choice:personalized}).
     */
    static final String APP_0_3_0 = "0.3.0";

    /**
     * A tag {@code v0.4.0} do {@code fluveny-app} (história 8.6b): a primeira versão do App que
     * renderiza a imagem enviada pelo Painel ({@code media:remote}).
     */
    static final String APP_0_4_0 = "0.4.0";

    /**
     * As conclusões ({@code completions}) que cada Tipo aceita (histórias 1.13 a 1.19, 3.2 a 3.5 e
     * 3.11). Os expositivos (Diálogo, Cartões de expressões, Expressão Útil destacada, Grammar
     * Time, Avatar, Leitura, Swipe) só são vistos; a Escolha, o Associar, as Lacunas, o Build a
     * Sentence e o Diagrama de Venn não se concluem sem Tentativa; a Fala pode ser pulada ("Não
     * posso falar agora"); a Resposta Livre só é vista (ENVIAR, sem mandar o texto), e o Extra Help
     * dela é Tentativa. Tipo fora do mapa não aceita nenhuma.
     */
    private static final Map<String, Set<Outcome>> COMPLETIONS =
            Map.ofEntries(
                    Map.entry(DialogueActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(CardsActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(ExpressionActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(ChoiceActivity.TYPE, Set.of()),
                    Map.entry(SpeechActivity.TYPE, Set.of(Outcome.SKIPPED)),
                    Map.entry(MatchActivity.TYPE, Set.of()),
                    Map.entry(GapsActivity.TYPE, Set.of()),
                    Map.entry(FreeActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(GrammarActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(AvatarActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(ReadingActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(SwipeActivity.TYPE, Set.of(Outcome.VIEWED)),
                    Map.entry(BuildActivity.TYPE, Set.of()),
                    Map.entry(VennActivity.TYPE, Set.of()));

    @Override
    public List<ActivityTypeSupport> activityTypes() {
        return List.of(
                new ActivityTypeSupport(ChoiceActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(DialogueActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(CardsActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(ExpressionActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(SpeechActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(MatchActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(GapsActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(FreeActivity.TYPE, APP_0_1_0),
                new ActivityTypeSupport(GrammarActivity.TYPE, APP_0_1_0),
                // História 3.1: as variantes da Escolha que o App 0.1.0 não renderiza.
                new ActivityTypeSupport(
                        ChoiceActivity.variantSupportType(ChoiceActivity.VARIANT_TRUE_FALSE),
                        APP_0_2_0),
                new ActivityTypeSupport(
                        ChoiceActivity.variantSupportType(ChoiceActivity.VARIANT_GUESS_WHO),
                        APP_0_2_0),
                // História 3.2: o Avatar, com a tag v0.3.0 do App.
                new ActivityTypeSupport(AvatarActivity.TYPE, APP_0_3_0),
                // História 3.3: a Leitura, com a tag v0.3.0 do App.
                new ActivityTypeSupport(ReadingActivity.TYPE, APP_0_3_0),
                // História 3.4: o Swipe, com a tag v0.3.0 do App.
                new ActivityTypeSupport(SwipeActivity.TYPE, APP_0_3_0),
                // História 3.5: o Build a Sentence, com a tag v0.3.0 do App.
                new ActivityTypeSupport(BuildActivity.TYPE, APP_0_3_0),
                // História 3.6: a Fala com personalized, listener ou expressions, com a tag v0.3.0
                // do App.
                new ActivityTypeSupport(SpeechActivity.PERSONALIZED_SUPPORT_TYPE, APP_0_3_0),
                // História 3.7: a Lacuna com profile ou personalized (e o Extra Help da Resposta
                // Livre com personalized), com a tag v0.3.0 do App.
                new ActivityTypeSupport(GapsActivity.PROFILE_SUPPORT_TYPE, APP_0_3_0),
                // História 3.8: a Escolha corrigida pelo gosto do Swipe (personalized), com a tag
                // v0.3.0 do App.
                new ActivityTypeSupport(ChoiceActivity.PERSONALIZED_SUPPORT_TYPE, APP_0_3_0),
                // História 3.11: o Diagrama de Venn, com a tag v0.3.0 do App.
                new ActivityTypeSupport(VennActivity.TYPE, APP_0_3_0),
                // História 8.6: a imagem enviada pelo Painel (source remote), que não é Tipo; a
                // publicação a recusa enquanto o App mínimo for anterior ao 0.4.0.
                new ActivityTypeSupport(RemoteMedia.SUPPORT_TYPE, APP_0_4_0));
    }

    /** Os Tipos com regra de conclusão; o teste confere que batem com {@link #activityTypes()}. */
    static Set<String> completionTypes() {
        return COMPLETIONS.keySet();
    }

    /** Se uma Atividade do Tipo pode ser concluída com {@code outcome}, sem correção. */
    public static boolean allowsCompletion(String type, Outcome outcome) {
        return COMPLETIONS.getOrDefault(type, Set.of()).contains(outcome);
    }
}
