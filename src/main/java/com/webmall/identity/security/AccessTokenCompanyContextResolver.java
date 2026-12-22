package com.webmall.identity.security;

import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextResolver;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * TEMPORARY (experimentation phase): signs a request in from the permanent access link token that the portal sends
 * in the {@code X-Access-Token} header. The membership, and through it the company, always come from the stored
 * token (company_user.token), never from a company id supplied by the client. It is NOT production
 * authentication: the token never expires.
 *
 * Replace this class (and AccessLinkService) with a resolver backed by real authentication; nothing else changes.
 * Switch it off with {@code webmall.security.access-link.enabled=false}.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "webmall.security.access-link.enabled", havingValue = "true", matchIfMissing = true)
public class AccessTokenCompanyContextResolver implements CompanyContextResolver {

    public static final String ACCESS_TOKEN_HEADER = "X-Access-Token";
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final CompanyUserRepository users;

    public AccessTokenCompanyContextResolver(CompanyUserRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyContext> resolve(HttpServletRequest request) {
        String token = request.getHeader(ACCESS_TOKEN_HEADER);
        if (token == null || token.isBlank()) {
            return Optional.empty(); // no access link in use: let the next resolver decide
        }
        // A presented but unknown token is refused outright; it never falls back to another identity.
        return Optional.of(lookup(token)
                .orElseThrow(() -> new UnauthenticatedException("This access link is not valid")));
    }

    /** The context of the active membership owning the token, if the token is well formed and known. */
    @Transactional(readOnly = true)
    public Optional<CompanyContext> lookup(String token) {
        if (token == null) {
            return Optional.empty();
        }
        String candidate = token.trim().toLowerCase();
        if (!UUID_FORMAT.matcher(candidate).matches()) {
            return Optional.empty();
        }
        return users.findByToken(candidate).flatMap(CompanyContexts::of);
    }
}
