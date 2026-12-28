package com.webmall.identity.security;

import com.webmall.shared.security.SessionPolicy;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextResolver;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
@Order(1)
public class MerchantSessions implements CompanyContextResolver {
    private static final String KEY = MerchantSessions.class.getName();
    private record Principal(long membership, long user, long company, long revision, Instant expires) implements java.io.Serializable {}
    private final CompanyUserRepository memberships;
    private final CompanyLookup companies;
    private final PasswordEncoder encoder;
    private final String dummyHash;
    private final Map<String, Integer> attempts = new HashMap<>();
    private Instant reset = Instant.EPOCH;

    private final SessionPolicy policy;

    public MerchantSessions(SessionPolicy policy, CompanyUserRepository memberships, CompanyLookup companies, PasswordEncoder encoder) {
        this.policy = policy;
        this.memberships = memberships;
        this.companies = companies;
        this.encoder = encoder;
        this.dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());
    }

    private synchronized void throttle(String email) {
        if (!Instant.now().isBefore(reset)) {
            attempts.clear();
            reset = Instant.now().plusSeconds(60);
        }
        if (attempts.size() >= 1000 || attempts.merge(email, 1, Integer::sum) > 10)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }

    public Optional<CompanyContext> context(CompanyUser member) {
        if (!member.isOwner() || member.getActivationHash() != null ||
                member.getUser().getIdentityProviderId() != null || member.getUser().getPasswordHash() == null)
            return Optional.empty();
        return CompanyContexts.of(member).filter(CompanyContext::isOwner)
                .filter(ctx -> companies.getView(ctx.companyId()).status() == CompanyStatus.ACTIVE);
    }

    public static void checkTransport(HttpServletRequest request) {
        String site = request.getHeader("Sec-Fetch-Site");
        if (!request.isSecure() || (site != null && !"same-origin".equals(site)))
            throw new UnauthenticatedException();
    }

    @Transactional(readOnly = true)
    public void login(HttpServletRequest request, String email, String password) {
        checkTransport(request);
        throttle(email.toLowerCase(java.util.Locale.ROOT));
        var owners = memberships.findByUserEmailIgnoreCaseOrderByIdAsc(email).stream()
                .filter(CompanyUser::isOwner).toList();
        // Do not silently pick a tenant if several owners match.
        var owner = owners.size() == 1 ? owners.get(0) : null;
        String hash = owner == null ? null : owner.getUser().getPasswordHash();
        if (!encoder.matches(password, hash == null ? dummyHash : hash) || hash == null || context(owner).isEmpty())
            throw new UnauthenticatedException();
        var old = request.getSession(false);
        if (old != null) old.invalidate();
        var session = request.getSession(true);
        Instant expires = policy.start(session, "merchant");
        session.setAttribute(KEY, new Principal(owner.getId(), owner.getUser().getId(), owner.getCompanyId(),
                owner.revision(), expires));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyContext> resolve(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute(KEY) instanceof Principal p)) return Optional.empty();
        checkTransport(request);
        SessionPolicy.check(request.getSession(false));
        if (!Instant.now().isBefore(p.expires())) throw new UnauthenticatedException();
        var context = memberships.findById(p.membership())
                .filter(m -> m.getCompanyId() == p.company() && m.getUser().getId() == p.user()
                        && m.revision() == p.revision()).flatMap(this::context);
        if (context.isEmpty()) throw new UnauthenticatedException();
        return context;
    }
}
