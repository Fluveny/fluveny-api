package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechPersonalized;
import java.util.ArrayList;
import java.util.List;

/**
 * As frases da Fala com as escolhas do Aluno (história 3.6, AD-8): função pura, sem estado. A mesma
 * regra roda no App ({@code src/player/speechTarget.ts}): a frase exibida é a primeira entrada de
 * {@code personalized} que se aplica ao Aluno ({@link StudentChoices#applies}) ou, se nenhuma, o
 * {@code target} (a reserva).
 */
final class SpeechTargets {

    private SpeechTargets() {}

    /**
     * A frase exibida ao Aluno: a primeira personalizada que se aplica ({@link
     * StudentChoices#applies}) ou, se nenhuma, o {@code target}. O Visitante ({@link
     * StudentVars#NONE}) fica sempre com o {@code target}, a não ser por uma entrada sem escolha
     * nem {@code whenLikes}.
     */
    static ContentText chosen(SpeechActivity activity, StudentVars studentVars) {
        if (activity.personalized() != null) {
            for (SpeechPersonalized entry : activity.personalized()) {
                if (StudentChoices.applies(entry.target(), entry.whenLikes(), studentVars)) {
                    return entry.target();
                }
            }
        }
        return activity.target();
    }

    /**
     * As formas aceitas: o {@code target}, as alternativas e todas as personalizadas, em todas as
     * variantes de pronome, cada uma com as Variáveis do Aluno no lugar dos placeholders.
     * Placeholder sem valor (o nome e o país, que o App troca pelos tokens, e toda Variável do
     * Visitante) fica e o {@link SpeechMatcher} o tira da conferência.
     */
    static List<String> forms(SpeechActivity activity, StudentVars studentVars) {
        List<ContentText> texts = new ArrayList<>();
        texts.add(activity.target());
        if (activity.alternatives() != null) {
            texts.addAll(activity.alternatives());
        }
        if (activity.personalized() != null) {
            activity.personalized().forEach(entry -> texts.add(entry.target()));
        }
        List<String> forms = new ArrayList<>();
        for (ContentText text : texts) {
            forms.addAll(StudentChoices.renderedVariants(text, studentVars));
        }
        return forms;
    }
}
