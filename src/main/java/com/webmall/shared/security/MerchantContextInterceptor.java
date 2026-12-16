package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Optional;

/**
 * Establishes the {@link MerchantContext} for every merchant-scoped API call and clears it afterwards.
 * The context comes only from the configured {@link MerchantContextResolver}, never from request parameters.
 */
@Component
public class MerchantContextInterceptor implements HandlerInterceptor {

    private final ObjectProvider<MerchantContextResolver> resolver;

    public MerchantContextInterceptor(ObjectProvider<MerchantContextResolver> resolver) {
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true; // CORS preflight carries no credentials
        }
        Optional<MerchantContext> context = Optional.ofNullable(resolver.getIfAvailable())
                .flatMap(r -> r.resolve(request));
        MerchantContextHolder.set(context.orElseThrow(UnauthenticatedException::new));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        MerchantContextHolder.clear();
    }
}
