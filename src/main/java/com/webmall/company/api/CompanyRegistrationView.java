package com.webmall.company.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CompanyRegistrationView(boolean success, boolean created, Long companyId, Long userId,
                                      boolean activationRequired, String activationToken,
                                      Instant activationTokenExpiresAt, Long invitationVersion) {
    @Override public String toString() { return "CompanyRegistrationView[redacted]"; }
}
