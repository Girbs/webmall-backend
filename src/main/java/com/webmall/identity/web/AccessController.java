package com.webmall.identity.web;

import com.webmall.identity.api.ResolveAccessRequest;
import com.webmall.identity.service.AccessLinkService;
import com.webmall.identity.service.PasswordRecovery;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/access")
public class AccessController {
    private final AccessLinkService links;
    private final PasswordRecovery recovery;

    public AccessController(AccessLinkService links, PasswordRecovery recovery) {
        this.links = links;
        this.recovery = recovery;
    }

    public record Forgot(@NotBlank @Email @Size(max = 254) String email) {
        @Override public String toString() { return "Forgot[redacted]"; }
    }

    public record Reset(@NotNull @Pattern(regexp = "[a-zA-Z0-9_-]{43}") String token,
                        @NotNull @Size(max = 1024) String password) {
        @Override public String toString() { return "Reset[redacted]"; }
    }

    @PostMapping(value = "/forgot-password", consumes = "application/json")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody Forgot request) {
        recovery.request(request.email());
    }

    @PostMapping(value = "/reset-password", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody Reset request) {
        recovery.reset(request.token(), request.password());
    }

    @PostMapping("/resolve")
    public AccessLinkService.Invitation resolve(@Valid @RequestBody ResolveAccessRequest request) {
        return links.inspect(request.activationToken());
    }

    public record Activation(@NotNull @Pattern(regexp = "[a-zA-Z0-9_-]{43}") String activationToken,
                             @NotNull @Size(max = 1024) String password) {
        @Override public String toString() { return "Activation[redacted]"; }
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@Valid @RequestBody Activation request) {
        var invite = links.inspect(request.activationToken());
        links.activate(request.activationToken(), recovery.encode(request.password(), invite));
    }
}
