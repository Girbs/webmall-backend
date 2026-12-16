package com.webmall.shared.security;

import java.util.Optional;

/** Thread-bound holder for the current {@link MerchantContext}; set and cleared by {@link MerchantContextInterceptor}. */
public final class MerchantContextHolder {

    private static final ThreadLocal<MerchantContext> CURRENT = new ThreadLocal<>();

    private MerchantContextHolder() {
    }

    public static void set(MerchantContext context) {
        CURRENT.set(context);
    }

    public static Optional<MerchantContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** The current context, or {@link UnauthenticatedException} when the request has none. */
    public static MerchantContext require() {
        return current().orElseThrow(UnauthenticatedException::new);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
