package com.webmall.identity.service;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessLinkServiceTests {
    @Test void rejectsNonPositiveLifetimes() {
        assertThatThrownBy(() -> new AccessLinkService(null, null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void compromisedPasswordRangesRejectMatchesAndInvalidResponses() throws Exception {
        String suffix = "A".repeat(35);
        String other = "B".repeat(35);
        PasswordScreening.checkRange(suffix, suffix + ":0\r\n" + other + ":1");
        assertThatThrownBy(() -> PasswordScreening.checkRange(suffix, suffix + ":15"))
                .isInstanceOf(com.webmall.shared.exception.BusinessRuleException.class);
        assertThatThrownBy(() -> PasswordScreening.checkRange(suffix, "<html>unavailable</html>"))
                .isInstanceOf(java.io.IOException.class);
    }
}
