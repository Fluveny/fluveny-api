package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.PronounVariants;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechPersonalized;
import com.fluveny.fluveny_backend.content.render.ContentRenderer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * As frases da Fala com as escolhas do Aluno (história 3.6, AD-8): função pura, sem estado. A mesma
 * regra roda no App ({@code src/player/speechTarget.ts}): a frase exibida é a primeira entrada de
 * {@code personalized} que se aplica ao Aluno ou, se nenhuma, o {@code target} (a reserva).
 */
final class SpeechTargets {

    /** O mesmo padrão de placeholder do {@code ContentRenderer}. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}\\s]+)}");

    /** O prefixo dos placeholders do avatar ({@code {avatar.<campo>}}). */
    static final String AVATAR_PREFIX = "avatar.";

    /** O prefixo dos placeholders dos gostos ({@code {likes.<item>}}). */
    static final String LIKES_PREFIX = "likes.";

    /** O valor de {@code {likes.<item>}} quando o Aluno marcou I LIKE. */
    static final String LIKE = "like";

    private SpeechTargets() {}

    /**
     * A frase exibida ao Aluno: a primeira personalizada que se aplica ou, se nenhuma, o {@code
     * target}. Uma entrada se aplica quando todo {@code {avatar.*}} e {@code {likes.*}} da variante
     * do pronome do Aluno tem valor e, com {@code whenLikes}, quando {@code likes.<whenLikes>} é
     * {@code like}. O Visitante ({@link StudentVars#NONE}) fica sempre com o {@code target}, a não
     * ser por uma entrada sem escolha nem {@code whenLikes}.
     */
    static ContentText chosen(SpeechActivity activity, StudentVars studentVars) {
        if (activity.personalized() != null) {
            for (SpeechPersonalized entry : activity.personalized()) {
                if (applies(entry, studentVars)) {
                    return entry.target();
                }
            }
        }
        return activity.target();
    }

    private static boolean applies(SpeechPersonalized entry, StudentVars studentVars) {
        Map<String, String> values = studentVars.values();
        if (entry.whenLikes() != null
                && !LIKE.equals(values.get(LIKES_PREFIX + entry.whenLikes()))) {
            return false;
        }
        String text = ContentRenderer.render(entry.target(), Map.of(), studentVars.pronounSet());
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if ((name.startsWith(AVATAR_PREFIX) || name.startsWith(LIKES_PREFIX))
                    && values.get(name) == null) {
                return false;
            }
        }
        return true;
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
            for (String variant : variants(text)) {
                forms.add(
                        ContentRenderer.render(
                                ContentText.plain(variant), studentVars.values(), null));
            }
        }
        return forms;
    }

    /** O texto, ou cada variante de pronome dele: o Visitante não manda pronome. */
    private static List<String> variants(ContentText text) {
        if (text.plainText() != null) {
            return List.of(text.plainText());
        }
        PronounVariants variants = text.pronounVariants();
        return List.of(variants.he(), variants.she(), variants.they());
    }
}
