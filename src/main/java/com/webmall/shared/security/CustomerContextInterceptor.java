package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Optional;

/** Establishes the {@link CustomerContext} for every customer API call and clears it afterwards. */
@Component
public class CustomerContextInterceptor implements HandlerInterceptor {

    private final ObjectProvider<CustomerContextResolver> resolver;

    public CustomerContextInterceptor(ObjectProvider<CustomerContextResolver> resolver) {
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true; // CORS preflight carries no credentials
        }
        response.setHeader("Cache-Control", "no-store");
        Optional<CustomerContext> context = resolver.orderedStream()
                .map(r -> r.resolve(request))
                .flatMap(Optional::stream)
                .findFirst();
        CustomerContextHolder.set(context.orElseThrow(UnauthenticatedException::new));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        CustomerContextHolder.clear();
    }
}
