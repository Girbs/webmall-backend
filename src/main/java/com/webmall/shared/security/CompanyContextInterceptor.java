package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Optional;

/**
 * Establishes the {@link CompanyContext} for every company-scoped API call and clears it afterwards.
 * The context comes only from the configured {@link CompanyContextResolver}, never from request parameters.
 */
@Component
public class CompanyContextInterceptor implements HandlerInterceptor {

    private final ObjectProvider<CompanyContextResolver> resolver;

    public CompanyContextInterceptor(ObjectProvider<CompanyContextResolver> resolver) {
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true; // CORS preflight carries no credentials
        }
        // Resolvers are tried in @Order sequence (the temporary access link first, then the dev mock user).
        Optional<CompanyContext> context = resolver.orderedStream()
                .map(r -> r.resolve(request))
                .flatMap(Optional::stream)
                .findFirst();
        CompanyContextHolder.set(context.orElseThrow(UnauthenticatedException::new));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        CompanyContextHolder.clear();
    }
}
