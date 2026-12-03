package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.GapsItem;
import com.fluveny.fluveny_backend.content.activity.GapsPersonalized;
import java.util.ArrayList;
import java.util.List;

/**
 * As respostas aceitas de um item das lacunas (Lacunas e Extra Help da Resposta Livre) com as
 * escolhas do Aluno (história 3.7, AD-8): função pura, sem estado. A mesma regra roda no mock do
 * App. Valem as entradas de {@code personalized} que se aplicam ao Aluno ({@link
 * StudentChoices#applies}); se nenhuma se aplica (ou o item não tem {@code personalized}), vale o
 * {@code accepted} de sempre, a reserva. Com alguma entrada aplicável a reserva não vale: senão
 * "straight" acertaria para quem tem cabelo {@code curly}.
 */
final class GapAnswers {

    private GapAnswers() {}

    /** As entradas de {@code personalized} que se aplicam ao Aluno, na ordem do conteúdo. */
    private static List<GapsPersonalized> applicable(GapsItem item, StudentVars studentVars) {
        if (item.personalized() == null) {
            return List.of();
        }
        return item.personalized().stream()
                .filter(entry ->
                        StudentChoices.applies(entry.accepted(), entry.whenLikes(), studentVars))
                .toList();
    }

    /**
     * As formas aceitas do item, em todas as variantes de pronome: as entradas aplicáveis com as
     * Variáveis do Aluno no lugar dos placeholders ou, sem nenhuma, o {@code accepted} cru. Os
     * tokens ({@code {name}}, {@code {country}}) ficam e contam como palavras.
     */
    static List<String> forms(GapsItem item, StudentVars studentVars) {
        List<GapsPersonalized> entries = applicable(item, studentVars);
        List<String> forms = new ArrayList<>();
        if (entries.isEmpty()) {
            item.accepted().forEach(accepted -> forms.addAll(StudentChoices.variants(accepted)));
        } else {
            entries.forEach(entry ->
                    forms.addAll(StudentChoices.renderedVariants(entry.accepted(), studentVars)));
        }
        return forms;
    }

    /**
     * A resposta do {@code expected}, crua (com os placeholders; o App renderiza): a primeira
     * entrada aplicável ou, sem nenhuma, o primeiro {@code accepted}.
     */
    static ContentText expected(GapsItem item, StudentVars studentVars) {
        List<GapsPersonalized> entries = applicable(item, studentVars);
        return entries.isEmpty() ? item.accepted().get(0) : entries.get(0).accepted();
    }
}
