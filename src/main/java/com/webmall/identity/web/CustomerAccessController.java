package com.webmall.identity.web;

import com.webmall.identity.service.RememberedDevices;
import com.webmall.shared.security.SessionPolicy;
import com.webmall.identity.security.CustomerSessions;
import com.webmall.identity.security.MerchantSessions;
import com.webmall.identity.service.CustomerAccess;
import com.webmall.shared.security.CustomerContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

@RestController
@RequestMapping("/webmall/api/v1/customers")
@lombok.extern.slf4j.Slf4j
@RequiredArgsConstructor
public class CustomerAccessController {
    private final SessionPolicy policy;
    private final RememberedDevices devices;
    private final CustomerAccess access;
    private final CustomerSessions sessions;

    public record Signup(@NotBlank @Size(max=75) String firstName, @NotBlank @Size(max=75) String lastName,
                         @NotBlank @Email @Size(max=254) @Pattern(regexp=".+@[^@]+\\.[^@.]+", message="Enter a complete email address") String email,
                         @NotBlank @Size(min=8,max=256) String password,
                         @Size(max=36) String referral, @AssertTrue boolean acceptTerms) {}
    public record EmailRequest(@NotBlank @Email @Size(max=254) String email) {}
    public record Credentials(@NotBlank @Email @Size(max=254) String email, @NotBlank @Size(max=256) String password, boolean remember) {}
    public record Link(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
                       @NotBlank @Size(min=8,max=256) String password) {}
    public record Change(@NotBlank @Size(max=256) String current, @NotBlank @Size(min=8,max=256) String password) {}

    @ExceptionHandler(CustomerAccess.EmailUnavailable.class)
    public org.springframework.http.ProblemDetail emailUnavailable() {
        var problem = org.springframework.http.ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
        problem.setProperty("code", "EMAIL_UNAVAILABLE");
        return problem;
    }

    @ModelAttribute
    void secure(HttpServletRequest request, HttpServletResponse response) {
        MerchantSessions.checkTransport(request);
        if (!request.getRequestURI().endsWith("/logout") && !request.getRequestURI().endsWith("/activity")) access.limitSource(request.getRemoteAddr());
        response.setHeader("Cache-Control", "no-store");
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void register(@Valid @RequestBody Signup data) {
        access.register(data.email().toLowerCase(Locale.ROOT), data.firstName().trim(), data.lastName().trim(), data.password(),data.referral());
    }

    @PostMapping("/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resend(@Valid @RequestBody EmailRequest data) {
        access.request(data.email().toLowerCase(Locale.ROOT), true);
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody EmailRequest data) {
        access.request(data.email().toLowerCase(Locale.ROOT), false);
    }

    @PostMapping("/verify")
    public void verify(@Valid @RequestBody Link link) {
        access.verify(link.token(), link.password());
    }

    @PostMapping("/reset-password")
    public void reset(@Valid @RequestBody Link link) {
        access.reset(link.token(), link.password());
    }

    @PostMapping("/me/password")
    public void change(@Valid @RequestBody Change data, HttpServletRequest request, HttpServletResponse response) {
        access.change(CustomerContextHolder.require().customerId(), data.current(), data.password());
        logout(request, response);
    }

    @PostMapping("/login")
    public void login(@Valid @RequestBody Credentials data, HttpServletRequest request, HttpServletResponse response) {
        String email = data.email().toLowerCase(Locale.ROOT);
        access.limit("login:" + email);
        try {
            var customer = sessions.login(request, email, data.password());
            devices.login(request, response, customer, data.remember());
            log.info("Customer signed in");
        } catch (com.webmall.shared.security.UnauthenticatedException denied) {
            log.warn("Customer sign-in denied");
            throw denied;
        }
    }

    @PostMapping(value="/resume", consumes="application/json")
    public void resume(HttpServletRequest request, HttpServletResponse response) {
        devices.resume(request, response);
    }

    @PostMapping(value="/me/activity", consumes="application/json")
    public SessionPolicy.Window activity(HttpServletRequest request) {
        CustomerContextHolder.require();
        return policy.activity(request.getSession(false), "customer");
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        devices.forget(request, response);
        if (CustomerSessions.signedIn(request)) request.getSession(false).invalidate();
    }
}
