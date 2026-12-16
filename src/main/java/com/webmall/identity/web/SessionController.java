package com.webmall.identity.web;

import com.webmall.identity.api.SessionView;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextHolder;
import com.webmall.shared.security.RolePermissions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Tells the portal who is signed in and what they may do (used only to shape the UI; the backend enforces). */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/session")
public class SessionController {

    private final boolean mockAuthentication;

    public SessionController(@Value("${webmall.security.mock-auth.enabled:false}") boolean mockAuthentication) {
        this.mockAuthentication = mockAuthentication;
    }

    @GetMapping
    public SessionView session() {
        MerchantContext ctx = MerchantContextHolder.require();
        return new SessionView(ctx.userId(), ctx.merchantId(), ctx.email(), ctx.fullName(), ctx.role(),
                RolePermissions.of(ctx.role()), ctx.locationIds().stream().sorted().toList(), mockAuthentication);
    }
}
