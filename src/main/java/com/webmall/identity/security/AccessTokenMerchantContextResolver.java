package com.webmall.identity.security;

import com.webmall.identity.domain.MerchantUser;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextResolver;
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
 * in the {@code X-Access-Token} header. The user, and through it the merchant, always come from the stored token,
 * never from a merchant id supplied by the client. It is NOT production authentication: the token never expires.
 *
 * Replace this class (and AccessLinkService) with a resolver backed by real authentication; nothing else changes.
 * Switch it off with {@code webmall.security.access-link.enabled=false}.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "webmall.security.access-link.enabled", havingValue = "true", matchIfMissing = true)
public class AccessTokenMerchantContextResolver implements MerchantContextResolver {

    public static final String ACCESS_TOKEN_HEADER = "X-Access-Token";
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final MerchantUserRepository users;

    public AccessTokenMerchantContextResolver(MerchantUserRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MerchantContext> resolve(HttpServletRequest request) {
        String token = request.getHeader(ACCESS_TOKEN_HEADER);
        if (token == null || token.isBlank()) {
            return Optional.empty(); // no access link in use: let the next resolver decide
        }
        // A presented but unknown token is refused outright; it never falls back to another identity.
        return Optional.of(toContext(lookup(token)
                .orElseThrow(() -> new UnauthenticatedException("This access link is not valid"))));
    }

    /** The active user owning the token, if the token is well formed and known. */
    public Optional<MerchantUser> lookup(String token) {
        if (token == null) {
            return Optional.empty();
        }
        String candidate = token.trim().toLowerCase();
        if (!UUID_FORMAT.matcher(candidate).matches()) {
            return Optional.empty();
        }
        return users.findByAccessToken(candidate).filter(MerchantUser::isActive);
    }

    static MerchantContext toContext(MerchantUser u) {
        return new MerchantContext(u.getId(), u.getMerchantId(), u.getEmail(), u.getFullName(), u.getRole(),
                u.getLocationIds());
    }
}
