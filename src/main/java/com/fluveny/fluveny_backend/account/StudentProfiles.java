package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * O perfil do Aluno (histórias 2.1, 2.9, 3.2 e 3.4): leitura e troca de nome, país, pronomes,
 * escolhas do Avatar e gostos do Swipe. O dono é sempre o da sessão.
 *
 * <p>É a montagem única do {@link StudentProfile}: {@code GET /students/me}, o login ({@link
 * Credentials}) e o cadastro ({@link RegisterStudent}) passam por {@link #toProfile(User)}.
 */
@Service
public class StudentProfiles {

    /** Depois disso sem confirmar o e-mail, o App mostra a faixa (história 2.8). */
    static final Duration EMAIL_CONFIRMATION_GRACE = Duration.ofDays(7);

    /** O tamanho máximo do nome, o mesmo do cadastro. */
    static final int MAX_NAME_LENGTH = 60;

    private final UserStore users;

    private final Countries countries;

    private final Clock clock;

    StudentProfiles(UserStore users, Countries countries, Clock clock) {
        this.users = users;
        this.countries = countries;
        this.clock = clock;
    }

    /** O perfil da conta; {@code 404} se ela sumiu entre a sessão e a leitura. */
    public StudentProfile get(String userId) {
        return toProfile(this.users.findById(userId).orElseThrow(StudentProfiles::notFound));
    }

    /**
     * Grava nome, país, pronomes (história 2.9), escolhas do Avatar (história 3.2) e gostos do
     * Swipe (história 3.4): a única porta de escrita deles, usada pela tela Conta, pelo Diálogo,
     * pelo Avatar e pelo Swipe ({@code learning}). Campo ausente não muda; o valor nulo ou em
     * branco limpa (os pronomes voltam a they/them). No avatar, só os campos com valor são
     * gravados, cada um por cima do anterior; nos gostos, cada item vem por cima do anterior e os
     * outros ficam. O corretor lê os pronomes a cada Tentativa, então a troca vale na Fala
     * seguinte.
     *
     * @throws ApiException {@code 400 VALIDATION_FAILED} sem nenhum campo, com o nome acima de
     *     {@value #MAX_NAME_LENGTH} caracteres, com o país fora da lista, com um valor do avatar
     *     fora do formato ({@link StudentAvatar#VALUE_PATTERN}) ou com um {@code itemKey} dos
     *     gostos fora do formato ({@link StudentLikes#ITEM_KEY_PATTERN}); nada é gravado
     */
    public StudentProfile updateProfile(String userId, ProfileChange change) {
        if (change == null || change.isEmpty()) {
            throw RegisterStudent.invalid("body", "Informe ao menos um campo.");
        }
        ProfileChange.Value<String> name = null;
        if (change.name() != null) {
            String value = blankToNull(change.name().value());
            if (value != null && value.length() > MAX_NAME_LENGTH) {
                throw RegisterStudent.invalid("name", "Use até 60 caracteres.");
            }
            name = ProfileChange.Value.of(value);
        }
        ProfileChange.Value<String> country = null;
        if (change.country() != null) {
            String value = blankToNull(change.country().value());
            if (value != null && !this.countries.contains(value)) {
                throw RegisterStudent.invalid("country", "Escolha um país da lista.");
            }
            country = ProfileChange.Value.of(value);
        }
        StudentAvatar avatar = change.avatar();
        if (avatar != null) {
            checkAvatar("skinTone", avatar.skinTone());
            checkAvatar("height", avatar.height());
            checkAvatar("hair", avatar.hair());
            checkAvatar("eyes", avatar.eyes());
            if (avatar.isEmpty()) {
                avatar = null;
            }
        }
        StudentLikes likes = change.likes();
        if (likes != null) {
            for (String itemKey : likes.items().keySet()) {
                if (!StudentLikes.validItemKey(itemKey)) {
                    throw RegisterStudent.invalid(
                            "likes",
                            "Use itemKey em camelCase, começando por letra minúscula, até "
                                    + StudentLikes.MAX_ITEM_KEY_LENGTH
                                    + " caracteres.");
                }
            }
            if (likes.isEmpty()) {
                likes = null;
            }
        }
        if (!this.users.updateProfile(
                userId, new ProfileChange(name, country, change.pronounSet(), avatar, likes))) {
            throw notFound();
        }
        return get(userId);
    }

    /** O perfil da conta, com a faixa calculada no relógio do servidor. */
    StudentProfile toProfile(User user) {
        return new StudentProfile(
                user.name(),
                user.email(),
                user.country(),
                user.pronounSet(),
                user.emailVerifiedAt() != null,
                emailConfirmationOverdue(user, this.clock.instant()),
                user.pendingEmail(),
                user.avatar(),
                (user.likes() == null || user.likes().isEmpty()) ? null : user.likes().items());
    }

    /**
     * Sem confirmar e com {@code createdAt + 7 dias <= now}. Sem {@code createdAt}, nunca (não há
     * de quando contar).
     */
    static boolean emailConfirmationOverdue(User user, Instant now) {
        return user.emailVerifiedAt() == null
                && user.createdAt() != null
                && !user.createdAt().plus(EMAIL_CONFIRMATION_GRACE).isAfter(now);
    }

    private static void checkAvatar(String field, String value) {
        if (!StudentAvatar.validValue(value)) {
            throw RegisterStudent.invalid(
                    "avatar." + field,
                    "Use palavras em minúsculas separadas por um espaço, até "
                            + StudentAvatar.MAX_LENGTH
                            + " caracteres.");
        }
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.strip();
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.detail());
    }
}
