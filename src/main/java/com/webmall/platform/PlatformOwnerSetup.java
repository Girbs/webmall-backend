package com.webmall.platform;

import com.webmall.identity.domain.User;
import com.webmall.identity.repository.UserRepository;
import com.webmall.identity.service.PasswordScreening;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Explicit one-time creation by a server operator. No right is granted until the new ID is pinned. */
@Component
@ConditionalOnProperty(name = "WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD")
class PlatformOwnerSetup implements ApplicationRunner {
    private final UserRepository users;
    private final Environment env;
    private final PasswordScreening screening;
    private final PasswordEncoder encoder;

    PlatformOwnerSetup(UserRepository users, Environment env, PasswordScreening screening, PasswordEncoder encoder) {
        this.users = users;
        this.env = env;
        this.screening = screening;
        this.encoder = encoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = env.getRequiredProperty("WEBMALL_PLATFORM_OWNER_EMAIL").trim().toLowerCase(java.util.Locale.ROOT);
        String password = env.getRequiredProperty("WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD");
        if (env.containsProperty("WEBMALL_PLATFORM_OWNER_ID") || email.length() > 254
                || !email.matches("[^@\\s]+@[^@\\s]+") || users.existsByEmailIgnoreCase(email)
                || password.codePointCount(0, password.length()) < 15 || password.length() > 1024
                || password.isBlank() || password.equalsIgnoreCase(email)) {
            throw new IllegalStateException("Owner setup requires a new email, a strong password and no configured owner ID");
        }
        screening.verify(password);
        var user = new User();
        user.setFullName("Platform Owner");
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(password));
        users.saveAndFlush(user);
        LoggerFactory.getLogger(getClass()).info("Created platform user ID {}. Remove bootstrap password and pin owner ID.", user.getId());
    }
}
