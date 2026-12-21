package com.webmall.merchant.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Answer of the onboarding endpoint. The merchant fields keep their existing names and position (flattened, so
 * {@code id} is still the company id and existing callers are unaffected); the fields below are added.
 *
 * @param success   always true: an unsuccessful registration is answered with an error status instead
 * @param created   false when the same partner had already been registered and the existing records are reused
 * @param companyId same value as {@code id}
 * @param userId    id of the owner (initial administrator) user
 * @param accessUrl permanent Merchant Portal link of the owner (TEMPORARY experimentation mechanism)
 */
public record MerchantRegistrationView(boolean success, boolean created, @JsonUnwrapped MerchantView merchant,
                                       Long companyId, Long userId, String accessUrl) {
}
