package com.fluveny.fluveny_backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fluveny.fluveny_backend.account.StudentLikes.Preference;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A leitura da conta para o corretor (histórias 2.4 e 3.6): o pronome e as Variáveis do Avatar e do
 * Swipe ({@code avatar.<campo>}, {@code likes.<item>}), sem nome nem país.
 */
class StudentIdentitiesTest {

    private final UserStore users = mock(UserStore.class);

    private final StudentIdentities identities = new StudentIdentities(this.users);

    private static final UUID METRICS_ID = UUID.randomUUID();

    private static User user(StudentAvatar avatar, StudentLikes likes) {
        return new User(
                "u1",
                "ana@example.com",
                "hash",
                LocalDate.of(1995, 5, 20),
                Role.STUDENT,
                AccountStatus.ACTIVE,
                METRICS_ID,
                "Ana",
                PronounSet.SHE,
                "0.1",
                "0.2",
                Instant.EPOCH,
                Instant.EPOCH,
                null,
                null,
                null,
                "Brazil",
                avatar,
                likes);
    }

    @Test
    void theVariablesComeFromTheAvatarAndTheLikes() {
        Map<String, Preference> items = new LinkedHashMap<>();
        items.put("coffee", Preference.LIKE);
        items.put("tea", Preference.DISLIKE);
        when(this.users.findById("u1"))
                .thenReturn(
                        Optional.of(
                                user(
                                        new StudentAvatar(null, "tall", "curly", null),
                                        new StudentLikes(items))));

        StudentIdentity identity = this.identities.get("u1");

        assertThat(identity.metricsId()).isEqualTo(METRICS_ID);
        assertThat(identity.pronounSet()).isEqualTo(PronounSet.SHE);
        assertThat(identity.variables())
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(
                                "avatar.height", "tall",
                                "avatar.hair", "curly",
                                "likes.coffee", "like",
                                "likes.tea", "dislike"));
        // Nome e país ficam fora (o App os troca pelos tokens); o toString não mostra os valores.
        assertThat(identity.variables()).doesNotContainKeys("name", "country");
        assertThat(identity.toString()).doesNotContain("curly", "coffee");
    }

    @Test
    void anAccountWithoutChoicesHasNoVariables() {
        when(this.users.findById("u1")).thenReturn(Optional.of(user(null, null)));
        assertThat(this.identities.get("u1").variables()).isEmpty();
    }
}
