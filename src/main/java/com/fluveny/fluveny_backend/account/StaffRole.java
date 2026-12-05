package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.platform.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Optional;

/**
 * Os papéis da equipe (história 4.2, AD-12): o subconjunto de {@link Role} que entra no Painel. O
 * contrato não expõe {@code STUDENT} nem {@code DEPLOY} no perfil da equipe.
 */
@Schema(name = "StaffRole")
public enum StaffRole {
    CONTENT_CREATOR,
    ADMIN;

    /** O {@link Role} da segurança deste papel. */
    public Role role() {
        return switch (this) {
            case ADMIN -> Role.ADMIN;
            case CONTENT_CREATOR -> Role.CONTENT_CREATOR;
        };
    }

    /** O papel da equipe de {@code role}; vazio para {@code STUDENT}, {@code DEPLOY} ou nulo. */
    public static Optional<StaffRole> of(Role role) {
        if (role == null) {
            return Optional.empty();
        }
        return switch (role) {
            case ADMIN -> Optional.of(ADMIN);
            case CONTENT_CREATOR -> Optional.of(CONTENT_CREATOR);
            case STUDENT, DEPLOY -> Optional.empty();
        };
    }
}
