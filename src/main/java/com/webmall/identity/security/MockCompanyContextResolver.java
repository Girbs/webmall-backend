package com.webmall.identity.security;

import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * DEVELOPMENT ONLY. Signs every request in as one configured seeded user so the portal can be built before real
 * authentication exists. The bean only exists when {@code webmall.security.mock-auth.enabled=true}, which is
 * set by the 'dev' profile alone, and {@code MockAuthGuard} aborts startup if that is combined with a
 * production profile.
 *
 * The user is chosen by server configuration (or the dev-only {@code X-Mock-User} header so the portal can
 * demo role switching) - it is never a company id supplied by an untrusted client.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "webmall.security.mock-auth.enabled", havingValue = "true")
public class MockCompanyContextResolver implements CompanyContextResolver {

    static final String MOCK_USER_HEADER = "X-Mock-User";

    private final CompanyUserRepository users;
    private final String defaultEmail;

    public MockCompanyContextResolver(CompanyUserRepository users,
                                       @Value("${webmall.security.mock-auth.user-email:owner@demo.webmall.test}")
                                       String defaultEmail) {
        this.users = users;
        this.defaultEmail = defaultEmail;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyContext> resolve(HttpServletRequest request) {
        if (CustomerSessions.signedIn(request)) return Optional.empty();
        String header = request.getHeader(MOCK_USER_HEADER);
        String email = header == null || header.isBlank() ? defaultEmail : header.trim();
        return users.findByUserEmailIgnoreCaseOrderByIdAsc(email).stream()
                .map(CompanyContexts::of)
                .flatMap(Optional::stream)
                .findFirst();
    }
}
