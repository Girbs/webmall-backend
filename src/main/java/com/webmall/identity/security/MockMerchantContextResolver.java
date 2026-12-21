package com.webmall.identity.security;

import com.webmall.identity.domain.MerchantUser;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextResolver;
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
 * demo role switching) - it is never a merchant id supplied by an untrusted client.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "webmall.security.mock-auth.enabled", havingValue = "true")
public class MockMerchantContextResolver implements MerchantContextResolver {

    static final String MOCK_USER_HEADER = "X-Mock-User";

    private final MerchantUserRepository users;
    private final String defaultEmail;

    public MockMerchantContextResolver(MerchantUserRepository users,
                                       @Value("${webmall.security.mock-auth.user-email:owner@demo.webmall.test}")
                                       String defaultEmail) {
        this.users = users;
        this.defaultEmail = defaultEmail;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MerchantContext> resolve(HttpServletRequest request) {
        String header = request.getHeader(MOCK_USER_HEADER);
        String email = header == null || header.isBlank() ? defaultEmail : header.trim();
        return users.findByEmailIgnoreCase(email)
                .filter(MerchantUser::isActive)
                .map(u -> new MerchantContext(u.getId(), u.getMerchantId(), u.getEmail(), u.getFullName(),
                        u.getRole(), u.getLocationIds()));
    }
}
