package com.webmall.identity.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.OwnerAccessProvider;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.UnauthenticatedException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
@Transactional
public class AccessLinkService implements OwnerAccessProvider {
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;
    private final CompanyUserRepository memberships;
    private final ObjectProvider<CompanyLookup> companies;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();

    public AccessLinkService(CompanyUserRepository memberships, ObjectProvider<CompanyLookup> companies,
                             @Value("${webmall.activation.ttl}") Duration ttl) {
        this.memberships = memberships;
        this.companies = companies;
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Invalid invitation lifetime");
        this.ttl = ttl;
    }

    @Override
    public Optional<CompanyRegistrationView> existing(String account, String contact, String email, Long replace) {
        if (memberships.lockOwnerSet() == null) throw new IllegalStateException("Missing owner permission set");
        var found = memberships.findBySalesforceAccountId(account);
        if (found.isEmpty()) {
            if (replace != null) throw conflict();
            return Optional.empty();
        }
        var m = found.get();
        if (!contact.equals(m.getSalesforceContactId()) || !m.getUser().getEmail().equalsIgnoreCase(email)) throw conflict();
        check(m);
        if (replace != null) {
            if (!replace.equals(m.getVersion()) || m.getActivationExpiresAt() == null) throw conflict();
            return Optional.of(issue(m, false));
        }
        return Optional.of(response(m, false, null));
    }

    @Override
    public CompanyRegistrationView provision(Long companyId, String email, String account, String contact) {
        var m = memberships.findByUserEmailIgnoreCaseOrderByIdAsc(email).stream()
                .filter(row -> companyId.equals(row.getCompanyId()) && row.isOwner()).findFirst().orElseThrow();
        if (account == null) return response(m, true, null);
        m.setSalesforceAccountId(account);
        m.setSalesforceContactId(contact);
        check(m);
        return issue(m, true);
    }

    private CompanyRegistrationView issue(CompanyUser m, boolean created) {
        if (m.getUser().getPasswordHash() != null) throw conflict();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        m.setActivationHash(hash(token));
        m.setActivationExpiresAt(Instant.now().plus(ttl).truncatedTo(ChronoUnit.MICROS));
        memberships.flush();
        return response(m, created, token);
    }

    private CompanyRegistrationView response(CompanyUser m, boolean created, String token) {
        boolean pending = m.getActivationExpiresAt() != null;
        if (m.getSalesforceAccountId() != null && !pending && m.getUser().getPasswordHash() == null) throw conflict();
        return new CompanyRegistrationView(true, created, m.getCompanyId(), m.getUser().getId(), pending,
                token, m.getActivationExpiresAt(), pending ? m.getVersion() : null);
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyRegistrationView status(String account, String contact) {
        var m = memberships.findBySalesforceAccountId(account).orElseThrow(AccessLinkService::conflict);
        if (!contact.equals(m.getSalesforceContactId())) throw conflict();
        check(m);
        return response(m, false, null);
    }

    @Override
    public void revoke(String account, String contact, long version) {
        var m = memberships.findBySalesforceAccountId(account).orElseThrow(AccessLinkService::conflict);
        if (!contact.equals(m.getSalesforceContactId()) || m.getVersion() != version || m.getActivationExpiresAt() == null)
            throw conflict();
        m.setActivationHash(null);
        m.setActivationExpiresAt(Instant.EPOCH);
    }

    private static BusinessRuleException conflict() {
        return new BusinessRuleException("Invitation requires review");
    }

    private CompanyView check(CompanyUser m) {
        var company = companies.getObject().getView(m.getCompanyId());
        if (company.status() != CompanyStatus.ACTIVE || !m.isActive() || !m.isOwner()
                || m.getPermissionSet().getStatus() != RecordStatus.ACTIVE
                || m.getUser().getStatus() != RecordStatus.ACTIVE || m.getUser().getIdentityProviderId() != null
                || memberships.countByUserId(m.getUser().getId()) != 1) throw new UnauthenticatedException();
        return company;
    }

    private CompanyUser pending(String token) {
        var m = memberships.findByActivationHash(hash(token)).orElseThrow(UnauthenticatedException::new);
        if (m.getActivationExpiresAt() == null || !m.getActivationExpiresAt().isAfter(Instant.now())
                || m.getUser().getPasswordHash() != null) throw new UnauthenticatedException();
        return m;
    }

    public record Invitation(String companyName, String merchantName, String email) {}

    @Transactional(readOnly = true)
    public Invitation inspect(String token) {
        var m = pending(token);
        return new Invitation(check(m).displayName(), m.getUser().getFullName(), m.getUser().getEmail());
    }

    // Recheck after screening. Never hold a database lock across the network call.
    // Clear the request-scoped persistence context so a concurrent restriction is observed.
    public void activate(String token, String encoded) {
        em.clear();
        memberships.lockInvitation(hash(token)).orElseThrow(UnauthenticatedException::new);
        var m = pending(token);
        check(m);
        m.getUser().setPasswordHash(encoded);
        m.setActivationHash(null);
        m.setActivationExpiresAt(null);
        memberships.flush();
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
