package com.webmall.identity.service;

import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.company.api.OwnerAccessProvider;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

/**
 * TEMPORARY (experimentation phase): issues the permanent, reusable access link of a user. The token is a random
 * UUID v4 (java.util.UUID uses SecureRandom), stored on the company membership (company_user.token), never derived
 * from an id or an email, and never logged. It is generated once and then only read, so a retried registration returns the same link.
 *
 * The public base URL comes from the single property {@code webmall.merchant-portal.base-url}
 * (environment variable MERCHANT_PORTAL_BASE_URL); nothing else builds access URLs.
 */
@Service
public class AccessLinkService implements OwnerAccessProvider {

    static final String ACCESS_PATH = "/access/";

    private final CompanyUserRepository users;
    private final String baseUrl;

    public AccessLinkService(CompanyUserRepository users,
                             @Value("${webmall.merchant-portal.base-url}") String configuredBaseUrl) {
        this.users = users;
        this.baseUrl = validatedBaseUrl(configuredBaseUrl);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OwnerRef> findActiveOwnerByEmail(String email) {
        return users.findByUserEmailIgnoreCaseOrderByIdAsc(email).stream()
                .filter(m -> m.isActive() && m.portalRole().filter(r -> r == Role.OWNER).isPresent())
                .findFirst()
                .map(m -> new OwnerRef(m.getUser().getId(), m.getCompanyId()));
    }

    /** The reported user id is the person's id (app_user.id), which is what Salesforce has always stored. */
    @Override
    @Transactional
    public OwnerAccess accessFor(Long userId, Long companyId) {
        CompanyUser membership = users.findByUserIdAndCompanyId(userId, companyId)
                .orElseThrow(() -> new NotFoundException("User", userId));
        if (membership.getToken() == null) {
            membership.setToken(UUID.randomUUID().toString());
            membership = users.saveAndFlush(membership);
        }
        return new OwnerAccess(membership.getUser().getId(), accessUrl(membership.getToken()));
    }

    String accessUrl(String token) {
        return baseUrl + ACCESS_PATH + token;
    }

    /** Public http(s) base URL without trailing slash; Railway private-network hosts are refused. */
    static String validatedBaseUrl(String value) {
        String text = value == null ? "" : value.trim();
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        URI uri;
        try {
            uri = URI.create(text);
        } catch (IllegalArgumentException e) {
            throw invalid("it is not a valid URL");
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null || scheme == null || !(scheme.equals("https") || scheme.equals("http"))) {
            throw invalid("it must be an absolute http(s) URL such as https://<public-domain>");
        }
        if (host.endsWith(".railway.internal")) {
            throw invalid("a Railway private-network address cannot be opened from a partner's browser; "
                    + "use the public HTTPS domain of the Merchant Portal");
        }
        if (uri.getRawPath() != null && !uri.getRawPath().isEmpty() || uri.getRawQuery() != null) {
            throw invalid("it must be a base URL without path or query");
        }
        return text;
    }

    private static IllegalStateException invalid(String reason) {
        return new IllegalStateException("MERCHANT_PORTAL_BASE_URL (webmall.merchant-portal.base-url) is invalid: "
                + reason);
    }
}
