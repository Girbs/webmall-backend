package com.webmall.shared.security;

import java.util.Optional;

/** Thread-bound holder for the current {@link CustomerContext}; set and cleared by {@link CustomerContextInterceptor}. */
public final class CustomerContextHolder {

    private static final ThreadLocal<CustomerContext> CURRENT = new ThreadLocal<>();

    private CustomerContextHolder() {
    }

    public static void set(CustomerContext context) {
        CURRENT.set(context);
    }

    public static Optional<CustomerContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** The current context, or {@link UnauthenticatedException} when the request has none. */
    public static CustomerContext require() {
        return current().orElseThrow(UnauthenticatedException::new);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
