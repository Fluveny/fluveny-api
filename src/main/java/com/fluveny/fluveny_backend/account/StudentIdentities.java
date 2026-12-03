package com.fluveny.fluveny_backend.account;

import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * A leitura da conta para {@code learning} (histórias 2.4 e 3.6, AD-3): o {@code metricsId} dos
 * eventos, o pronome do corretor e as Variáveis do Avatar e do Swipe da Fala, sem e-mail, nome nem
 * país. O {@code userId} vem sempre da sessão de quem chama.
 */
@Service
public class StudentIdentities {

    private final UserStore users;

    StudentIdentities(UserStore users) {
        this.users = users;
    }

    /**
     * @throws ApiException {@code 404 NOT_FOUND} se a conta sumiu entre a sessão e a leitura
     */
    public StudentIdentity get(String userId) {
        return this.users
                .findById(userId)
                .map(user ->
                        new StudentIdentity(
                                user.metricsId(),
                                user.pronounSet(),
                                variables(user.avatar(), user.likes())))
                .orElseThrow(
                        () -> new ApiException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.detail()));
    }

    /**
     * As Variáveis {@code avatar.<campo>} e {@code likes.<item>} (AD-8), só as que têm valor: as
     * chaves da gramática fechada dos placeholders, sem as chaves {@code {}}.
     */
    static Map<String, String> variables(StudentAvatar avatar, StudentLikes likes) {
        Map<String, String> variables = new HashMap<>();
        if (avatar != null) {
            putIfPresent(variables, "avatar.skinTone", avatar.skinTone());
            putIfPresent(variables, "avatar.height", avatar.height());
            putIfPresent(variables, "avatar.hair", avatar.hair());
            putIfPresent(variables, "avatar.eyes", avatar.eyes());
        }
        if (likes != null) {
            likes.items()
                    .forEach((itemKey, preference) ->
                            variables.put("likes." + itemKey, preference.value()));
        }
        return variables;
    }

    private static void putIfPresent(Map<String, String> variables, String key, String value) {
        if (value != null) {
            variables.put(key, value);
        }
    }
}
