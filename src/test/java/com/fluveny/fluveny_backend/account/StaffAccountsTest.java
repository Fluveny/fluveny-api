package com.fluveny.fluveny_backend.account;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fluveny.fluveny_backend.account.infrastructure.OneTimeTokenStore;
import com.fluveny.fluveny_backend.account.infrastructure.User;
import com.fluveny.fluveny_backend.account.infrastructure.UserStore;
import com.fluveny.fluveny_backend.mail.MailSender;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

/**
 * A reativação de um convite numa transação só (história 4.3): se o link novo não sai, a transação
 * é desfeita (o status não fica {@code INVITED} sem link) e nenhum e-mail é enfileirado.
 */
class StaffAccountsTest {

    private static final String ID = "0123456789abcdef01234567";

    @Test
    void aReactivatedInviteWithoutANewLinkRollsBack() {
        UserStore users = mock(UserStore.class);
        OneTimeTokenStore tokens = mock(OneTimeTokenStore.class);
        MailSender mail = mock(MailSender.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        when(transactions.getTransaction(any())).thenReturn(status);
        Instant now = Instant.parse("2026-12-04T15:00:00Z");
        // A conta continua DEACTIVATED na leitura do reissue: o link novo não sai.
        User deactivated =
                new User(
                        ID,
                        "carla@example.com",
                        null,
                        null,
                        Role.CONTENT_CREATOR,
                        AccountStatus.DEACTIVATED,
                        UUID.randomUUID(),
                        "Carla",
                        null,
                        null,
                        null,
                        null,
                        now,
                        null,
                        null,
                        null);
        when(users.findById(ID)).thenReturn(Optional.of(deactivated));
        when(users.changeStaffStatus(ID, AccountStatus.DEACTIVATED, AccountStatus.INVITED))
                .thenReturn(true);
        AccountSetup setup =
                new AccountSetup(
                        users,
                        tokens,
                        mock(Passwords.class),
                        mail,
                        Clock.fixed(now, ZoneOffset.UTC),
                        "https://app.example.test");
        StaffAccounts accounts =
                new StaffAccounts(
                        users, setup, mock(ApplicationEventPublisher.class), transactions);

        assertThatThrownBy(() -> accounts.reactivate(ID)).isInstanceOf(IllegalStateException.class);

        verify(transactions).rollback(status);
        verify(transactions, never()).commit(any());
        verify(mail, never()).enqueue(anyString(), anyString(), anyString(), any());
    }
}
