package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * O perfil da conta da equipe (história 4.2): a montagem única do {@link StaffProfile}, usada pelo
 * login da equipe ({@link Credentials}) e pelo {@code GET /staff/me}.
 */
@Service
public class StaffProfiles {

    private final UserStore users;

    StaffProfiles(UserStore users) {
        this.users = users;
    }

    /**
     * O perfil da conta da equipe; {@code 404} se ela sumiu entre a sessão e a leitura ou se não é
     * da equipe.
     */
    public StaffProfile get(String userId) {
        return this.users
                .findById(userId)
                .flatMap(StaffProfiles::toProfile)
                .orElseThrow(
                        () -> new ApiException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.detail()));
    }

    /** O perfil da conta, se ela é da equipe. */
    static Optional<StaffProfile> toProfile(User user) {
        return StaffRole.of(user.role())
                .map(role ->
                        new StaffProfile(
                                blankToNull(user.name()),
                                user.email(),
                                role,
                                user.contentApprover()));
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.strip();
    }
}
