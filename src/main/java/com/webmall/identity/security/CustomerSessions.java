package com.webmall.identity.security;

import com.webmall.shared.security.SessionPolicy;
import com.webmall.identity.domain.Customer;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.CustomerContextResolver;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@Order(1)
public class CustomerSessions implements CustomerContextResolver {
    private static final String KEY = CustomerSessions.class.getName();
    private record Principal(long customer, long user, long revision, Instant expires) implements java.io.Serializable {}
    private final CustomerRepository customers;
    private final PasswordEncoder encoder;
    private final String dummy;

    private final SessionPolicy policy;

    public CustomerSessions(SessionPolicy policy, CustomerRepository customers, PasswordEncoder encoder) {
        this.policy = policy;
        this.customers = customers;
        this.encoder = encoder;
        dummy = encoder.encode(UUID.randomUUID().toString());
    }

    public static boolean enabled(Customer c) {
        return c.getVerifiedAt() != null && c.getUser().getIdentityProviderId() == null
                && c.getUser().getPasswordHash() != null && CustomerContexts.of(c).isPresent();
    }

    @Transactional(readOnly = true)
    public Customer login(HttpServletRequest request, String email, String password) {
        MerchantSessions.checkTransport(request);
        var customer = customers.findByUserEmailIgnoreCase(email).filter(CustomerSessions::enabled);
        if (!encoder.matches(password, customer.map(c -> c.getUser().getPasswordHash()).orElse(dummy)))
            throw new UnauthenticatedException();
        var c = customer.orElseThrow(UnauthenticatedException::new);
        start(request, c);
        return c;
    }

    public void start(HttpServletRequest request, Customer c) {
        var old = request.getSession(false);
        if (old != null) old.invalidate();
        var session = request.getSession(true);
        Instant expires = policy.start(session, "customer");
        session.setAttribute(KEY, new Principal(c.getId(), c.getUser().getId(), c.revision(), expires));
    }

    public static boolean signedIn(HttpServletRequest request) {
        var session = request.getSession(false);
        return session != null && session.getAttribute(KEY) instanceof Principal;
    }

    public static void refresh(HttpServletRequest request, long revision) {
        if (!signedIn(request)) return;
        var session = request.getSession(false);
        var p = (Principal) session.getAttribute(KEY);
        session.setAttribute(KEY, new Principal(p.customer(), p.user(), revision, p.expires()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CustomerContext> resolve(HttpServletRequest request) {
        if (!signedIn(request)) return Optional.empty();
        MerchantSessions.checkTransport(request);
        var p = (Principal) request.getSession(false).getAttribute(KEY);
        SessionPolicy.check(request.getSession(false));
        if (!Instant.now().isBefore(p.expires())) throw new UnauthenticatedException();
        var context = customers.findById(p.customer()).filter(c -> c.getUser().getId() == p.user()
                && c.revision() == p.revision() && enabled(c)).flatMap(CustomerContexts::of);
        if (context.isEmpty()) throw new UnauthenticatedException();
        return context;
    }
}
