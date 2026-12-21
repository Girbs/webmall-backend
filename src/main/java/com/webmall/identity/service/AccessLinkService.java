package com.webmall.identity.service;

import com.webmall.identity.domain.MerchantUser;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.merchant.api.OwnerAccessProvider;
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
 * UUID v4 (java.util.UUID uses SecureRandom), stored on the user, never derived from an id or an email, and never
 * logged. It is generated once and then only read, so a retried registration returns the same link.
 *
 * The public base URL comes from the single property {@code webmall.merchant-portal.base-url}
 * (environment variable MERCHANT_PORTAL_BASE_URL); nothing else builds access URLs.
 */
@Service
public class AccessLinkService implements OwnerAccessProvider {

    static final String ACCESS_PATH = "/access/";

    private final MerchantUserRepository users;
    private final String baseUrl;

    public AccessLinkService(MerchantUserRepository users,
                             @Value("${webmall.merchant-portal.base-url}") String configuredBaseUrl) {
        this.users = users;
        this.baseUrl = validatedBaseUrl(configuredBaseUrl);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OwnerRef> findActiveOwnerByEmail(String email) {
        return users.findByEmailIgnoreCase(email)
                .filter(u -> u.isActive() && u.getRole() == Role.OWNER)
                .map(u -> new OwnerRef(u.getId(), u.getMerchantId()));
    }

    @Override
    @Transactional
    public OwnerAccess accessFor(Long userId) {
        MerchantUser user = users.findById(userId).orElseThrow(() -> new NotFoundException("User", userId));
        if (user.getAccessToken() == null) {
            user.setAccessToken(UUID.randomUUID().toString());
            user = users.saveAndFlush(user);
        }
        return new OwnerAccess(user.getId(), accessUrl(user.getAccessToken()));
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
