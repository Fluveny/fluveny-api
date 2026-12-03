package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.ChoiceItem;
import com.fluveny.fluveny_backend.content.activity.ChoicePersonalized;

/**
 * A opção certa de um item da Escolha com os gostos do Aluno (história 3.8, AD-8): função pura, sem
 * estado. Vale a primeira entrada de {@code personalized} cujo item do Swipe o Aluno marcou I LIKE
 * ({@link StudentChoices#likes}, a mesma regra do {@code whenLikes} da Fala e das lacunas); sem
 * nenhuma (ou sem {@code personalized}), o {@code correctOptionKey}, a reserva de quem não gosta,
 * não tem a Variável ou é Visitante ({@link StudentVars#NONE}).
 */
final class ChoiceAnswers {

    private ChoiceAnswers() {}

    /** A opção certa do item para o Aluno. */
    static String correctOptionKey(ChoiceItem item, StudentVars studentVars) {
        if (item.personalized() != null) {
            for (ChoicePersonalized entry : item.personalized()) {
                if (StudentChoices.likes(entry.whenLikes(), studentVars)) {
                    return entry.correctOptionKey();
                }
            }
        }
        return item.correctOptionKey();
    }
}
