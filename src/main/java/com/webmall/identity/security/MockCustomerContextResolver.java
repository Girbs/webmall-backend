package com.webmall.identity.security;

import com.webmall.identity.repository.CustomerRepository;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.CustomerContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * DEVELOPMENT ONLY, the customer counterpart of {@link MockCompanyContextResolver}: signs every request in as the
 * seeded customer named by the dev-only {@code X-Mock-User} header (or the configured default). It only exists when
 * {@code webmall.security.mock-auth.enabled=true}, which {@code MockAuthGuard} forbids together with a production profile.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "webmall.security.mock-auth.enabled", havingValue = "true")
public class MockCustomerContextResolver implements CustomerContextResolver {

    static final String MOCK_USER_HEADER = "X-Mock-User";

    private final CustomerRepository customers;
    private final String defaultEmail;

    public MockCustomerContextResolver(CustomerRepository customers,
                                       @Value("${webmall.security.mock-auth.customer-email:customer@demo.webmall.test}")
                                       String defaultEmail) {
        this.customers = customers;
        this.defaultEmail = defaultEmail;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CustomerContext> resolve(HttpServletRequest request) {
        String header = request.getHeader(MOCK_USER_HEADER);
        String email = header == null || header.isBlank() ? defaultEmail : header.trim();
        return customers.findByUserEmailIgnoreCase(email).flatMap(CustomerContexts::of);
    }
}
