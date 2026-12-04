package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fluveny.fluveny_backend.account.AccountSetup;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.StaffAccount;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * O runner do primeiro Administrador sem Spring (história 4.1): a falha na partida não derruba a
 * API nem vaza o e-mail; o convite pendente de outro e-mail é avisado sem os endereços; os ramos
 * sem efeito deixam uma linha no log.
 */
@ExtendWith(OutputCaptureExtension.class)
class BootstrapAdministratorTest {

    private static final String EMAIL = "coordenacao@example.com";

    private static final String OLD_EMAIL = "antiga@example.com";

    private final AccountSetup setup = mock(AccountSetup.class);

    private final BootstrapAdministrator runner = new BootstrapAdministrator(this.setup, EMAIL);

    @Test
    void aFailureAtStartupIsLoggedWithoutTheEmailNorTheMessage(CapturedOutput output) {
        String message = "E11000 duplicate key: { email: \"" + EMAIL + "\" }";
        when(this.setup.accountsWithRole(Role.ADMIN)).thenThrow(new IllegalStateException(message));

        assertThatNoException()
                .isThrownBy(() -> this.runner.run(new DefaultApplicationArguments()));

        String log = output.getOut() + output.getErr();
        assertThat(log).contains("IllegalStateException").doesNotContain(EMAIL);
        assertThat(log).doesNotContain(message).doesNotContain("E11000");
    }

    @Test
    void aPendingInviteOfAnotherEmailIsReportedWithoutAddressesAndStillRenewed(
            CapturedOutput output) {
        when(this.setup.accountsWithRole(Role.ADMIN))
                .thenReturn(List.of(new StaffAccount("id-1", AccountStatus.INVITED)));
        when(this.setup.hasEmail("id-1", EMAIL)).thenReturn(false);
        when(this.setup.renewExpiredLink("id-1")).thenReturn(true);

        this.runner.bootstrap();

        verify(this.setup).renewExpiredLink("id-1");
        verify(this.setup, never())
                .invite(
                        ArgumentMatchers.anyString(),
                        ArgumentMatchers.any(),
                        ArgumentMatchers.any());
        String log = output.getOut() + output.getErr();
        assertThat(log)
                .contains("o convite pendente é de outro e-mail")
                .doesNotContain(EMAIL)
                .doesNotContain(OLD_EMAIL);
    }

    @Test
    void aPendingInviteOfTheSameEmailIsNotReported(CapturedOutput output) {
        when(this.setup.accountsWithRole(Role.ADMIN))
                .thenReturn(List.of(new StaffAccount("id-1", AccountStatus.INVITED)));
        when(this.setup.hasEmail("id-1", EMAIL)).thenReturn(true);
        when(this.setup.renewExpiredLink("id-1")).thenReturn(false);

        this.runner.bootstrap();

        assertThat(output.getOut() + output.getErr())
                .doesNotContain("o convite pendente é de outro e-mail")
                .contains("com link no prazo: nada a enviar")
                .doesNotContain(EMAIL);
    }

    @Test
    void anExistingAdministratorLeavesALine(CapturedOutput output) {
        when(this.setup.accountsWithRole(Role.ADMIN))
                .thenReturn(List.of(new StaffAccount("id-1", AccountStatus.ACTIVE)));

        this.runner.bootstrap();

        assertThat(output.getOut() + output.getErr())
                .contains("já existe Administrador; nada a criar")
                .doesNotContain(EMAIL);
    }
}
