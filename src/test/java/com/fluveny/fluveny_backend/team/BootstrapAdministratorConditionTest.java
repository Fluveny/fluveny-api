package com.fluveny.fluveny_backend.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fluveny.fluveny_backend.account.AccountSetup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Sem {@code BOOTSTRAP_ADMIN_EMAIL} (ou vazia), o runner do primeiro Administrador nem existe
 * (história 4.1): nada é lido nem gravado na partida. Sem Mongo.
 */
class BootstrapAdministratorConditionTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner()
                    .withBean(AccountSetup.class, () -> mock(AccountSetup.class))
                    .withUserConfiguration(BootstrapAdministrator.class);

    @Test
    void withoutThePropertyThereIsNoRunner() {
        this.context.run(ctx -> assertThat(ctx).doesNotHaveBean(BootstrapAdministrator.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void withABlankPropertyThereIsNoRunner(String value) {
        this.context
                .withPropertyValues(BootstrapAdministrator.PROPERTY + "=" + value)
                .run(ctx -> assertThat(ctx).doesNotHaveBean(BootstrapAdministrator.class));
    }

    @Test
    void withAnEmailTheRunnerExists() {
        this.context
                .withPropertyValues(BootstrapAdministrator.PROPERTY + "=coordenacao@example.com")
                .run(ctx -> assertThat(ctx).hasSingleBean(BootstrapAdministrator.class));
    }
}
