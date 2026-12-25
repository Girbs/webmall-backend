package com.webmall.identity.web;

import com.webmall.identity.api.ResolveAccessRequest;
import com.webmall.identity.service.AccessLinkService;
import com.webmall.identity.service.PasswordScreening;
import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/access")
public class AccessController {
    private final AccessLinkService links;
    private final PasswordScreening screening;
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);

    public AccessController(AccessLinkService links, PasswordScreening screening) {
        this.links = links;
        this.screening = screening;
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
        String password = request.password();
        if (password.codePointCount(0, password.length()) < 15 || password.isBlank()
                || password.equalsIgnoreCase(invite.email()) || password.equalsIgnoreCase(invite.companyName())
                || password.equalsIgnoreCase(invite.merchantName()))
            throw new BusinessRuleException("Choose a different password");
        screening.verify(password);
        links.activate(request.activationToken(), encoder.encode(password));
    }
}
