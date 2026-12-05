package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Conferência de e-mail e senha para o login de {@code auth} (história 2.3, FR-3). E-mail
 * desconhecido, senha errada e conta sem senha utilizável ({@code INVITED}) dão o mesmo {@link
 * Outcome#INVALID}. O e-mail desconhecido roda o BCrypt contra um hash fixo, para o tempo não
 * revelar a conta. Só com a senha certa a conta {@code DEACTIVATED} é revelada ({@link
 * Outcome#DEACTIVATED}).
 *
 * <p>Cada entrada é de um público ({@link Audience}, história 4.2): o App do Aluno só aceita {@code
 * STUDENT}, e o Painel só a equipe. Conta do outro público, mesmo com a senha certa e mesmo
 * desativada, dá o mesmo {@link Outcome#INVALID}: a equipe não usa o App, e o Aluno não entra no
 * Painel. O papel só é olhado depois da senha, como o status.
 *
 * <p>Nem o e-mail nem a senha vão para o log.
 */
@Service
public class Credentials {

    private final UserStore users;

    private final Passwords passwords;

    private final StudentProfiles profiles;

    Credentials(UserStore users, Passwords passwords, StudentProfiles profiles) {
        this.users = users;
        this.passwords = passwords;
        this.profiles = profiles;
    }

    /** Confere as credenciais no login do Aluno ({@link Audience#STUDENT}). */
    public Verification verify(String email, String password) {
        return verify(email, password, Audience.STUDENT);
    }

    /**
     * Confere as credenciais.
     *
     * @param email como digitado; normalizado como no cadastro
     * @param password como digitada; conferida em NFC e, se falhar, como veio
     * @param audience quem pode entrar por aqui
     */
    public Verification verify(String email, String password, Audience audience) {
        Optional<User> found =
                (email == null)
                        ? Optional.empty()
                        : this.users.findByEmail(RegisterStudent.normalizeEmail(email));
        if (found.isEmpty()) {
            this.passwords.burn(password);
            return Verification.INVALID;
        }
        User user = found.get();
        if (user.status() == AccountStatus.INVITED) {
            // Sem senha utilizável até aceitar o convite (Épico 4).
            this.passwords.burn(password);
            return Verification.INVALID;
        }
        if (!this.passwords.matches(password, user.passwordHash())) {
            return Verification.INVALID;
        }
        if (!audience.admits(user.role())) {
            return Verification.INVALID;
        }
        return switch (user.status()) {
            case ACTIVE ->
                    (audience == Audience.STUDENT)
                            ? new Verification(
                                    Outcome.VERIFIED,
                                    user.id(),
                                    user.role(),
                                    this.profiles.toProfile(user),
                                    null)
                            : new Verification(
                                    Outcome.VERIFIED,
                                    user.id(),
                                    user.role(),
                                    null,
                                    StaffProfiles.toProfile(user).orElseThrow());
            case DEACTIVATED -> Verification.DEACTIVATED;
            case INVITED -> Verification.INVALID;
        };
    }

    /** Quem entra por uma porta de login (história 4.2). */
    public enum Audience {
        /** O App do Aluno: só {@code STUDENT}. */
        STUDENT,
        /** O Painel: só {@code ADMIN} e {@code CONTENT_CREATOR}. */
        STAFF;

        boolean admits(Role role) {
            return switch (this) {
                case STUDENT -> role == Role.STUDENT;
                case STAFF -> StaffRole.of(role).isPresent();
            };
        }
    }

    /** O resultado da conferência. */
    public enum Outcome {
        /** Senha certa e conta {@code ACTIVE}. */
        VERIFIED,
        /** Qualquer outra coisa sem a senha certa, inclusive e-mail desconhecido. */
        INVALID,
        /** Senha certa, conta {@code DEACTIVATED}. */
        DEACTIVATED
    }

    /**
     * O resultado e, só em {@link Outcome#VERIFIED}, a conta.
     *
     * @param userId o id da conta, para a sessão
     * @param role o papel da conta
     * @param profile o perfil do Aluno para a resposta, só em {@link Audience#STUDENT}
     * @param staff o perfil da equipe para a resposta, só em {@link Audience#STAFF}
     */
    public record Verification(
            Outcome outcome, String userId, Role role, StudentProfile profile, StaffProfile staff) {

        static final Verification INVALID =
                new Verification(Outcome.INVALID, null, null, null, null);

        static final Verification DEACTIVATED =
                new Verification(Outcome.DEACTIVATED, null, null, null, null);

        /** Sem e-mail nem nome. */
        @Override
        public String toString() {
            return "Verification[" + this.outcome + "]";
        }
    }
}
