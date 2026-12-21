package com.webmall.identity.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessLinkServiceTests {

    @Test
    void acceptsAPublicHttpsBaseUrlAndStripsTheTrailingSlash() {
        assertThat(AccessLinkService.validatedBaseUrl("https://webmall-marchand.up.railway.app/"))
                .isEqualTo("https://webmall-marchand.up.railway.app");
        assertThat(AccessLinkService.validatedBaseUrl(" https://portal.webmall.example "))
                .isEqualTo("https://portal.webmall.example");
    }

    @Test
    void refusesARailwayPrivateNetworkAddress() {
        assertThatThrownBy(() -> AccessLinkService.validatedBaseUrl("http://webmall-marchand.railway.internal"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("private-network");
    }

    @Test
    void refusesBlankRelativeOrPathBearingValues() {
        for (String bad : new String[]{"", "   ", "webmall-marchand.railway.internal", "ftp://x.example",
                "https://portal.example/app", "https://portal.example?x=1"}) {
            assertThatThrownBy(() -> AccessLinkService.validatedBaseUrl(bad))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("MERCHANT_PORTAL_BASE_URL");
        }
    }
}
