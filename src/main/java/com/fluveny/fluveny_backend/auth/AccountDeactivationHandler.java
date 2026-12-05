package com.fluveny.fluveny_backend.auth;

import com.fluveny.fluveny_backend.platform.events.AccountDeactivated;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Trata o {@link AccountDeactivated} (história 4.3, AD-13), na mesma thread e na mesma transação da
 * desativação: encerra todas as sessões da conta ({@link Sessions#revokeForDeactivation}). A
 * próxima requisição com qualquer uma delas responde {@code 401 ACCOUNT_DEACTIVATED}. Uma falha
 * lança e desfaz a desativação.
 */
@Component
class AccountDeactivationHandler {

    private final Sessions sessions;

    AccountDeactivationHandler(Sessions sessions) {
        this.sessions = sessions;
    }

    @EventListener
    @Order(AccountDeactivated.HANDLER_ORDER)
    void on(AccountDeactivated deactivation) {
        this.sessions.revokeForDeactivation(deactivation.userId());
    }
}
