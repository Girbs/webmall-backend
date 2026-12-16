package com.webmall.shared.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import jakarta.annotation.PostConstruct;

/**
 * Fail-fast guard: the application refuses to start if mock authentication is enabled while a production
 * profile is active, so the mock merchant context can never leak into a real deployment.
 */
@Configuration
public class MockAuthGuard {

    static final Profiles PRODUCTION_PROFILES = Profiles.of("prod", "production", "live", "staging");

    private final Environment environment;
    private final boolean mockAuthEnabled;

    public MockAuthGuard(Environment environment,
                         @Value("${webmall.security.mock-auth.enabled:false}") boolean mockAuthEnabled) {
        this.environment = environment;
        this.mockAuthEnabled = mockAuthEnabled;
    }

    @PostConstruct
    void verify() {
        if (mockAuthEnabled && environment.acceptsProfiles(PRODUCTION_PROFILES)) {
            throw new IllegalStateException(
                    "webmall.security.mock-auth.enabled=true is forbidden when a production profile "
                            + "(prod/production/live/staging) is active. Disable mock authentication.");
        }
    }
}
