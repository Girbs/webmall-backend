package com.webmall.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The mock merchant context must be impossible to run in production. */
class MockAuthGuardTests {

    private static MockAuthGuard guard(boolean mockEnabled, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return new MockAuthGuard(env, mockEnabled);
    }

    @Test
    void refusesToStartWhenMockAuthIsEnabledInProduction() {
        for (String profile : new String[]{"prod", "production", "live", "staging"}) {
            assertThatThrownBy(() -> guard(true, "postgres", profile).verify())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("forbidden");
        }
    }

    @Test
    void allowsMockAuthInDevelopmentAndAnythingWhenDisabled() {
        assertThatCode(() -> guard(true, "dev").verify()).doesNotThrowAnyException();
        assertThatCode(() -> guard(false, "prod").verify()).doesNotThrowAnyException();
        assertThatCode(() -> guard(false).verify()).doesNotThrowAnyException();
    }
}
