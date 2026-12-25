package com.webmall.shared.security;

import com.webmall.company.web.CompanyController;
import com.webmall.identity.web.AccessController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class ProvisioningGuard implements HandlerInterceptor {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ProvisioningGuard.class);
    private final byte[] expected;

    public ProvisioningGuard(@Value("${webmall.provisioning.secret}") String secret) {
        expected = secret.length() < 32 ? null : ("Bearer " + secret).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method) || !"POST".equals(request.getMethod())) return true;
        boolean provisioning = CompanyController.class.isAssignableFrom(method.getBeanType());
        if (!provisioning && !AccessController.class.isAssignableFrom(method.getBeanType())) return true;
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        if (!request.isSecure()) {
            log.warn("Rejected insecure onboarding request");
            throw new UnauthenticatedException();
        }
        if (provisioning) {
            String header = request.getHeader("Authorization");
            if (expected == null || header == null || !MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8))) {
                log.warn("Rejected provisioning client");
                throw new UnauthenticatedException();
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (handler instanceof HandlerMethod method && CompanyController.class.isAssignableFrom(method.getBeanType())
                && "POST".equals(request.getMethod()) && (ex != null || response.getStatus() >= 400)) {
            log.warn("Provisioning operation {} failed with HTTP {}", method.getMethod().getName(), response.getStatus());
        }
    }
}
