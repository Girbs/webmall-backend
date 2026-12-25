package com.webmall.identity.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ResolveAccessRequest(@NotNull @Pattern(regexp = "[a-zA-Z0-9_-]{43}") String activationToken) {
    @Override public String toString() { return "Invitation[redacted]"; }
}
