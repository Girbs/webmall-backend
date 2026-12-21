package com.webmall.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of the access link resolution call. The token travels in the body, not in the URL, so it is not logged. */
public record ResolveAccessRequest(@NotBlank @Size(max = 64) String accessToken) {
}
