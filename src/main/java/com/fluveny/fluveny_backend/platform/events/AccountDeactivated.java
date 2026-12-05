package com.fluveny.fluveny_backend.platform.events;

import java.util.Objects;

/**
 * Uma conta da equipe foi desativada pelo Administrador (história 4.3, FR-32, AD-13): publicado por
 * {@code account} dentro da transação da desativação, depois de mudar o {@code status} para {@code
 * DEACTIVATED}. {@code auth} trata num {@code @EventListener} síncrono e encerra todas as sessões
 * da conta na mesma transação; uma falha desfaz a desativação.
 *
 * <p>Só vive em memória: nunca vai para {@code events} nem para o log.
 *
 * @param userId o id da conta
 */
public record AccountDeactivated(String userId) {

    /** A ordem dos tratadores dos módulos ({@code @Order}). */
    public static final int HANDLER_ORDER = 100;

    public AccountDeactivated {
        Objects.requireNonNull(userId, "userId");
    }

    /** Só o tipo: nada de id. */
    @Override
    public String toString() {
        return "AccountDeactivated[***]";
    }
}
