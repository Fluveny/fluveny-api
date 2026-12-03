package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.PronounVariants;
import com.fluveny.fluveny_backend.content.render.ContentRenderer;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A regra das entradas {@code personalized} (histórias 3.6, 3.7 e 3.8, AD-8), comum à Fala ({@link
 * SpeechTargets}), às lacunas ({@link GapAnswers}) e à Escolha ({@link ChoiceAnswers}): função
 * pura, sem estado. A mesma regra roda no App.
 */
final class StudentChoices {

    /** O mesmo padrão de placeholder do {@code ContentRenderer}. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}\\s]+)}");

    /** O prefixo dos placeholders do avatar ({@code {avatar.<campo>}}). */
    static final String AVATAR_PREFIX = "avatar.";

    /** O prefixo dos placeholders dos gostos ({@code {likes.<item>}}). */
    static final String LIKES_PREFIX = "likes.";

    /** O valor de {@code {likes.<item>}} quando o Aluno marcou I LIKE. */
    static final String LIKE = "like";

    private StudentChoices() {}

    /**
     * Se a entrada se aplica ao Aluno: todo {@code {avatar.*}} e {@code {likes.*}} da variante do
     * pronome dele tem valor e, com {@code whenLikes}, {@code likes.<whenLikes>} é {@code like}. O
     * Visitante ({@link StudentVars#NONE}) só tem as entradas sem escolha nem {@code whenLikes},
     * que o {@code ContentValidator} recusa.
     */
    static boolean applies(ContentText text, String whenLikes, StudentVars studentVars) {
        Map<String, String> values = studentVars.values();
        if (whenLikes != null && !likes(whenLikes, studentVars)) {
            return false;
        }
        String rendered = ContentRenderer.render(text, Map.of(), studentVars.pronounSet());
        Matcher matcher = PLACEHOLDER.matcher(rendered);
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
     * Se o Aluno marcou I LIKE no item do Swipe ({@code likes.<itemKey>} é {@code like}). Sem valor
     * ({@code dislike}, Swipe pulado, Visitante), não.
     */
    static boolean likes(String itemKey, StudentVars studentVars) {
        return LIKE.equals(studentVars.values().get(LIKES_PREFIX + itemKey));
    }

    /** O texto, ou cada variante de pronome dele: o Visitante não manda pronome. */
    static List<String> variants(ContentText text) {
        if (text.plainText() != null) {
            return List.of(text.plainText());
        }
        PronounVariants variants = text.pronounVariants();
        return List.of(variants.he(), variants.she(), variants.they());
    }

    /**
     * Cada variante de pronome do texto com as Variáveis do Aluno no lugar dos placeholders.
     * Placeholder sem valor (o nome e o país, que o App troca pelos tokens, e toda Variável do
     * Visitante) fica.
     */
    static List<String> renderedVariants(ContentText text, StudentVars studentVars) {
        return variants(text).stream()
                .map(variant ->
                        ContentRenderer.render(
                                ContentText.plain(variant), studentVars.values(), null))
                .toList();
    }
}
