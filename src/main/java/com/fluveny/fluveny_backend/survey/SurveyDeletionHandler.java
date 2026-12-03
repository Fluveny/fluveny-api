package com.fluveny.fluveny_backend.survey;

import com.fluveny.fluveny_backend.platform.events.AccountDeletionRequested;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyResponseStore;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Trata o {@link AccountDeletionRequested} (histórias 2.10 e 3.10, NFR7), na mesma thread e na
 * mesma transação da exclusão: apaga a resposta do Aluno em {@code survey_responses}. O {@code
 * SURVEY_ANSWERED} fica em {@code events}, só com as notas e o {@code metricsId}, que perde o
 * vínculo com a pessoa. Uma falha lança e desfaz a exclusão inteira.
 */
@Component
class SurveyDeletionHandler {

    private final SurveyResponseStore store;

    SurveyDeletionHandler(SurveyResponseStore store) {
        this.store = store;
    }

    // Ordem fixa: um tratador de teste (ou de outra história) roda depois e prova o rollback.
    @EventListener
    @Order(AccountDeletionRequested.HANDLER_ORDER)
    void on(AccountDeletionRequested deletion) {
        this.store.deleteAllFor(deletion.userId());
    }
}
