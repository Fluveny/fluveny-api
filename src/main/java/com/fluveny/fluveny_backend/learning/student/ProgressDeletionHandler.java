package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.platform.events.AccountDeletionRequested;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Trata o {@link AccountDeletionRequested} (história 2.10, NFR7), na mesma thread e na mesma
 * transação da exclusão: apaga o Progresso do Aluno em {@code activity_results} e {@code
 * unit_progress} e os Badges em {@code badges} (história 3.9). Os {@code visitor_attempts} ficam:
 * depois da migração (2.6), nada liga o {@code deviceId} à conta. Uma falha lança e desfaz a
 * exclusão inteira.
 */
@Component
class ProgressDeletionHandler {

    private final ActivityResultStore results;

    private final UnitProgressStore progress;

    private final BadgeStore badges;

    ProgressDeletionHandler(
            ActivityResultStore results, UnitProgressStore progress, BadgeStore badges) {
        this.results = results;
        this.progress = progress;
        this.badges = badges;
    }

    // Ordem fixa: um tratador de teste (ou de outra história) roda depois e prova o rollback.
    @EventListener
    @Order(AccountDeletionRequested.HANDLER_ORDER)
    void on(AccountDeletionRequested deletion) {
        this.results.deleteAllFor(deletion.userId());
        this.progress.deleteAllFor(deletion.userId());
        this.badges.deleteAllFor(deletion.userId());
    }
}
