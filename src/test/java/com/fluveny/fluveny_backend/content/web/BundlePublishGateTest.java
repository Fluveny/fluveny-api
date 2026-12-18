package com.fluveny.fluveny_backend.content.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

/**
 * O portão da publicação do pacote do repositório (história 8.10): ligado só com {@code local} ou
 * {@code test} e sem {@code prod}; as outras rotas do controller passam sempre.
 */
class BundlePublishGateTest {

    private static boolean passes(String profiles, String methodName) throws Exception {
        MockEnvironment environment = new MockEnvironment();
        if (!profiles.isEmpty()) {
            environment.setActiveProfiles(profiles.split(","));
        }
        Method method = null;
        for (Method candidate : AdminUnitVersionController.class.getDeclaredMethods()) {
            if (candidate.getName().equals(methodName)) {
                method = candidate;
            }
        }
        assertThat(method).isNotNull();
        HandlerMethod handler = new HandlerMethod(mock(AdminUnitVersionController.class), method);
        return new BundlePublishGate(environment)
                .preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), handler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "test", "local,test"})
    void localOrTestWithoutProdLetsThePublishThrough(String profiles) throws Exception {
        assertThat(passes(profiles, "publish")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "prod", "prod,test", "test,prod", "local,prod"})
    void anyOtherSetOfProfilesIs404(String profiles) {
        assertThatThrownBy(() -> passes(profiles, "publish"))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        ex -> {
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                            assertThat(ex.getCode()).isEqualTo("BUNDLE_PUBLISH_DISABLED");
                        });
    }

    @Test
    void thePromotionRoutesAreNeverGated() throws Exception {
        assertThat(passes("prod", "export")).isTrue();
        assertThat(passes("prod", "importVersion")).isTrue();
        assertThat(passes("prod", "version")).isTrue();
    }
}
