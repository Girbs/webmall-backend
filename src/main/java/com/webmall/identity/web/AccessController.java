package com.webmall.identity.web;

import com.webmall.identity.api.ResolveAccessRequest;
import com.webmall.identity.api.SessionView;
import com.webmall.identity.security.AccessTokenCompanyContextResolver;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * TEMPORARY (experimentation phase): the Merchant Portal sends the token of a permanent access link and learns who
 * it belongs to. The user and company come from the stored token, never from the client. The answer holds no
 * token, no credential and no more than the session endpoint already returns.
 */
@RestController
@RequestMapping("/webmall/api/v1/access")
public class AccessController {

    private final ObjectProvider<AccessTokenCompanyContextResolver> resolver;

    public AccessController(ObjectProvider<AccessTokenCompanyContextResolver> resolver) {
        this.resolver = resolver;
    }

    @PostMapping("/resolve")
    @Transactional(readOnly = true)
    public SessionView resolve(@Valid @RequestBody ResolveAccessRequest request) {
        AccessTokenCompanyContextResolver tokens = resolver.getIfAvailable();
        if (tokens == null) {
            throw new UnauthenticatedException("Access links are disabled");
        }
        CompanyContext ctx = tokens.lookup(request.accessToken())
                .orElseThrow(() -> new UnauthenticatedException("This access link is not valid"));
        return SessionController.sessionOf(ctx, false);
    }
}
