package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Consulta de {@code auth} a cada requisição com sessão (AD-12): a conta existe e está {@code
 * ACTIVE}?
 */
@Service
public class ActiveUsers {

    private final UserStore users;

    ActiveUsers(UserStore users) {
        this.users = users;
    }

    /** A conta ativa do id, com o papel; vazio se não existe ou não está {@code ACTIVE}. */
    public Optional<ActiveUser> find(String userId) {
        return this.users
                .findById(userId)
                .filter(user -> user.status() == AccountStatus.ACTIVE)
                .map(user ->
                        new ActiveUser(
                                user.id(),
                                user.role(),
                                user.metricsId(),
                                user.contentApprover(),
                                blankToNull(user.name())));
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.strip();
    }

    /**
     * Se a conta do id é da equipe ({@code ADMIN} ou {@code CONTENT_CREATOR}) e está {@code
     * DEACTIVATED} (desativada pelo Administrador, história 4.3): a sessão dela responde {@code 401
     * ACCOUNT_DEACTIVATED}. Aluno, outro status ou conta que sumiu: {@code false}.
     */
    public boolean isDeactivatedStaff(String userId) {
        return this.users
                .findById(userId)
                .filter(user -> StaffRole.of(user.role()).isPresent())
                .map(user -> user.status() == AccountStatus.DEACTIVATED)
                .orElse(false);
    }

    /**
     * Uma conta ativa.
     *
     * @param metricsId o identificador de {@code events} da conta (história 3.10); nulo na equipe
     * @param contentApprover se a conta da equipe é Aprovadora de conteúdo (história 8.9)
     * @param name o nome da conta, sem os espaços das pontas; nulo se não tem
     */
    public record ActiveUser(
            String userId, Role role, UUID metricsId, boolean contentApprover, String name) {

        /** Uma conta sem {@code metricsId} (a equipe). */
        public ActiveUser(String userId, Role role) {
            this(userId, role, null, false, null);
        }

        /** Sem o nome. */
        @Override
        public String toString() {
            return "ActiveUser[role=" + this.role + "]";
        }
    }
}
