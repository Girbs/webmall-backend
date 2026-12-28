package com.webmall.identity.web;

import com.webmall.shared.security.SessionPolicy;
import com.webmall.identity.api.SessionView;
import com.webmall.identity.api.SessionView.BranchRole;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.webmall.identity.security.MerchantSessions;
import com.webmall.identity.service.PasswordRecovery;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import java.util.Map;
import java.util.TreeMap;

/** Tells the portal who is signed in and what they may do (used only to shape the UI; the backend enforces). */
@RestController
@RequestMapping("/webmall/api/v1/merchants")
public class SessionController {

    private final SessionPolicy policy;
    private final boolean mockAuthentication;

    private final MerchantSessions sessions;

    private final PasswordRecovery passwords;

    public SessionController(SessionPolicy policy, MerchantSessions sessions, PasswordRecovery passwords,
                             @Value("${webmall.security.mock-auth.enabled:false}") boolean mockAuthentication) {
        this.policy = policy;
        this.passwords = passwords;
        this.sessions = sessions;
        this.mockAuthentication = mockAuthentication;
    }

    public record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 1024) String password) {
        @Override public String toString() { return "Login[redacted]"; }
    }

    @PostMapping(value = "/login", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void login(@Valid @RequestBody Login login, HttpServletRequest request) {
        sessions.login(request, login.email(), login.password());
    }

    @PostMapping(value = "/logout", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        MerchantSessions.checkTransport(request);
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    public record ChangePassword(@NotBlank @Size(max = 1024) String currentPassword,
                                 @NotBlank @Size(max = 1024) String newPassword) {
        @Override public String toString() { return "ChangePassword[redacted]"; }
    }

    @PostMapping(value = "/me/password", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePassword body, HttpServletRequest request) {
        // A demo identity alone must never authorize a credential change.
        var context = sessions.resolve(request).orElseThrow(UnauthenticatedException::new);
        passwords.change(context, body.currentPassword(), body.newPassword());
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    @PostMapping(value="/me/activity", consumes="application/json")
    public SessionPolicy.Window activity(HttpServletRequest request,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="false") boolean pos) {
        CompanyContextHolder.require();
        return policy.activity(request.getSession(false), pos ? "pos" : "merchant");
    }

    @GetMapping("/me/session")
    public SessionView session() {
        return sessionOf(CompanyContextHolder.require(), mockAuthentication);
    }

    /** Effective permissions are the ones read from the owner set and the roles held at each branch. */
    static SessionView sessionOf(CompanyContext ctx, boolean mockAuthentication) {
        Map<Long, BranchRole> roles = new TreeMap<>();
        ctx.branches().forEach((id, access) -> roles.put(id, new BranchRole(access.roleName(), access.permissions())));
        return new SessionView(ctx.userId(), ctx.companyId(), ctx.email(), ctx.fullName(), ctx.isOwner(),
                ctx.permissions(), ctx.ownerPermissions(), ctx.branchIds().stream().sorted().toList(), roles,
                mockAuthentication, ctx.features());
    }
}
