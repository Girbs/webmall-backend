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
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(PlatformOwnerSetup.class);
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
        try {
            createOwner();
        } catch (com.webmall.shared.exception.BusinessRuleException rejected) {
            LOG.error("Owner setup skipped. Choose a different password.");
        } catch (org.springframework.web.server.ResponseStatusException unavailable) {
            LOG.error("Owner setup skipped. Password screening unavailable. Check outbound HTTPS and retry.");
        } catch (RuntimeException failure) {
            LOG.error("Owner setup failed ({}). Verify the database and configuration before retrying.",
                    failure.getClass().getSimpleName());
        }
    }

    private void createOwner() {
        String email = env.getProperty("WEBMALL_PLATFORM_OWNER_EMAIL", "").trim().toLowerCase(java.util.Locale.ROOT);
        String password = env.getRequiredProperty("WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD");
        if (env.containsProperty("WEBMALL_PLATFORM_OWNER_ID")) {
            LOG.error("Owner setup skipped. Remove the bootstrap password when an owner ID is configured.");
            return;
        }
        if (email.length() > 254 || !email.matches("[^@\\s]+@[^@\\s]+")) {
            LOG.error("Owner setup skipped. Check WEBMALL_PLATFORM_OWNER_EMAIL.");
            return;
        }
        if (password.codePointCount(0, password.length()) < 15 || password.length() > 1024
                || password.isBlank() || password.equalsIgnoreCase(email)) {
            LOG.error("Owner setup skipped. Use a unique password of 15 to 1024 characters.");
            return;
        }
        if (users.existsByEmailIgnoreCase(email)) {
            LOG.error("Owner setup skipped. Email already registered. Check previous setup logs or use a new dedicated address.");
            return;
        }
        screening.verify(password);
        var user = new User();
        user.setFullName("Platform Owner");
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(password));
        users.saveAndFlush(user);
        LOG.info("Created platform user ID {}. Remove bootstrap password and pin owner ID.", user.getId());
    }
}
