package com.webmall.identity.web;

import com.webmall.identity.api.SessionView;
import com.webmall.identity.api.SessionView.BranchRole;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.TreeMap;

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
        return sessionOf(CompanyContextHolder.require(), mockAuthentication);
    }

    /** Effective permissions are the ones read from the owner set and the roles held at each branch. */
    static SessionView sessionOf(CompanyContext ctx, boolean mockAuthentication) {
        Map<Long, BranchRole> roles = new TreeMap<>();
        ctx.branches().forEach((id, access) -> roles.put(id, new BranchRole(access.roleName(), access.permissions())));
        return new SessionView(ctx.userId(), ctx.companyId(), ctx.email(), ctx.fullName(), ctx.isOwner(),
                ctx.permissions(), ctx.ownerPermissions(), ctx.branchIds().stream().sorted().toList(), roles,
                mockAuthentication);
    }
}
