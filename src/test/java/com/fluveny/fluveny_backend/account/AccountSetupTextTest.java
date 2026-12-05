package com.fluveny.fluveny_backend.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fluveny.fluveny_backend.account.infrastructure.OneTimeTokenStore;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.mail.MailPriority;
import com.fluveny.fluveny_backend.mail.MailSender;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O texto do e-mail de definição de senha (história 4.1), sem Spring: assunto, prioridade, link sem
 * barra dobrada, em inglês, e a saudação pela regra do {@code isPlainName} ("Hi!" sem nome).
 */
class AccountSetupTextTest {

    private static final Instant NOW = Instant.parse("2026-12-04T12:00:00Z");

    private final List<String> to = new ArrayList<>();

    private final List<String> texts = new ArrayList<>();

    private final List<String> subjects = new ArrayList<>();

    private final List<MailPriority> priorities = new ArrayList<>();

    private final MailSender mail =
            new MailSender() {
                @Override
                public void enqueue(String to, String subject, String text, MailPriority priority) {
                    AccountSetupTextTest.this.to.add(to);
                    AccountSetupTextTest.this.subjects.add(subject);
                    AccountSetupTextTest.this.texts.add(text);
                    AccountSetupTextTest.this.priorities.add(priority);
                }

                @Override
                public void enqueuePurgedOnSend(
                        String to, String subject, String text, MailPriority priority) {
                    enqueue(to, subject, text, priority);
                }
            };

    private void invite(String appUrl, String name) {
        UserStore users = mock(UserStore.class);
        when(users.insert(any())).thenReturn(Optional.of("0".repeat(24)));
        AccountSetup.InviteOutcome outcome =
                new AccountSetup(
                                users,
                                mock(OneTimeTokenStore.class),
                                new Passwords(),
                                this.mail,
                                Clock.fixed(NOW, ZoneOffset.UTC),
                                appUrl)
                        .invite(" Coordenacao@Example.com ", Role.ADMIN, name);
        assertThat(outcome).isEqualTo(AccountSetup.InviteOutcome.INVITED);
    }

    @Test
    void theMailIsPlainTextHighPriorityWithTheLink() {
        invite("https://app.fluveny.test", null);
        assertThat(this.to).containsExactly("coordenacao@example.com");
        assertThat(this.subjects).containsExactly("Set your Fluveny password");
        assertThat(this.priorities).containsExactly(MailPriority.HIGH);
        assertThat(this.texts.getFirst())
                .startsWith("Hi!\n")
                .containsPattern(
                        "\nhttps://app\\.fluveny\\.test/definir-senha\\?token=[A-Za-z0-9_-]{43}\n")
                .contains("The link works for 7 days and only once.")
                .doesNotContain("<");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://app.fluveny.test/", " https://app.fluveny.test// "})
    void theTrailingSlashOfTheAppUrlIsCut(String appUrl) {
        invite(appUrl, null);
        assertThat(this.texts.getFirst())
                .contains("\nhttps://app.fluveny.test/definir-senha?token=")
                .doesNotContain("test//");
    }

    @Test
    void aPlainNameGreetsByName() {
        invite("https://app.fluveny.test", "Bia");
        assertThat(this.texts.getFirst()).startsWith("Hi, Bia!\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Clique em site.com", "https://golpe.example", "Ana2"})
    void aNameThatIsNotPlainIsJustHi(String name) {
        invite("https://app.fluveny.test", name);
        assertThat(this.texts.getFirst()).startsWith("Hi!\n").doesNotContain(name.strip() + "!");
    }

    @Test
    void aStudentIsNeverInvited() {
        AccountSetup setup =
                new AccountSetup(
                        mock(UserStore.class),
                        mock(OneTimeTokenStore.class),
                        new Passwords(),
                        this.mail,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        "https://app.fluveny.test");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> setup.invite("ana@example.com", Role.STUDENT, null));
        assertThat(this.texts).isEmpty();
    }
}
