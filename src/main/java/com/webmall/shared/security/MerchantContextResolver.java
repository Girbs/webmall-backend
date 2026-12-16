package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

/**
 * Strategy that determines the authenticated merchant user for a request.
 * Today: the mock implementation in the identity module (dev profiles only).
 * Later: an implementation backed by the Spring Security context / validated token. Nothing else changes.
 */
public interface MerchantContextResolver {

    Optional<MerchantContext> resolve(HttpServletRequest request);
}
