package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

/**
 * Strategy that determines the signed-in customer for a request. Today: the dev-only mock in the identity module.
 * Later: an implementation backed by real authentication. Nothing else changes.
 */
public interface CustomerContextResolver {

    Optional<CustomerContext> resolve(HttpServletRequest request);
}
