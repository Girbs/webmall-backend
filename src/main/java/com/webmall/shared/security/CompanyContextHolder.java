package com.webmall.shared.security;

import java.util.Optional;

/** Thread-bound holder for the current {@link CompanyContext}; set and cleared by {@link CompanyContextInterceptor}. */
public final class CompanyContextHolder {

    private static final ThreadLocal<CompanyContext> CURRENT = new ThreadLocal<>();

    private CompanyContextHolder() {
    }

    public static void set(CompanyContext context) {
        CURRENT.set(context);
    }

    public static Optional<CompanyContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** The current context, or {@link UnauthenticatedException} when the request has none. */
    public static CompanyContext require() {
        return current().orElseThrow(UnauthenticatedException::new);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
