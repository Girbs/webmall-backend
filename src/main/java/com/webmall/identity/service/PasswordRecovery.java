package com.webmall.identity.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.security.MerchantSessions;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.UnauthenticatedException;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.exception.ForbiddenException;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityManager;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.Supplier;
import com.webmall.identity.domain.User;
import java.util.Map;
import java.util.concurrent.*;

@Service
public class PasswordRecovery {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(PasswordRecovery.class);
    private static final int LIFETIME_SECONDS = 30 * 60;
    private final String platformEmail;
    private final SecureRandom random = new SecureRandom();
    private final ThreadPoolExecutor queue = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64));
    private final Map<String, Integer> requests = new HashMap<>();
    private final Map<String, Integer> shopperAttempts = new HashMap<>();
    private Instant window = Instant.EPOCH;
    private final CompanyUserRepository memberships;
    private final MerchantSessions sessions;
    private final CompanyLookup companies;
    private final PasswordScreening screening;
    private final PasswordEncoder encoder;
    private final RecoveryMail mail;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final EntityManager em;

    public PasswordRecovery(CompanyUserRepository memberships, MerchantSessions sessions, CompanyLookup companies,
                            PasswordScreening screening, PasswordEncoder encoder, RecoveryMail mail, JdbcTemplate db,
                            TransactionTemplate tx, EntityManager em,
                            @Value("${WEBMALL_PLATFORM_OWNER_EMAIL:}") String platformEmail) {
        this.platformEmail = platformEmail.trim();
        this.memberships = memberships;
        this.sessions = sessions;
        this.companies = companies;
        this.screening = screening;
        this.encoder = encoder;
        this.mail = mail;
        this.db = db;
        this.tx = tx;
        this.em = em;
    }

    @PreDestroy
    void stop() { queue.shutdownNow(); }

    private void throttle(String key) { throttle(requests, key, 500, 5); }

    public void throttleCustomer(String key, int attempts) { throttle(shopperAttempts, key, 5000, attempts); }

    private synchronized void throttle(Map<String, Integer> counters, String key, int capacity, int attempts) {
        if (!Instant.now().isBefore(window)) {
            requests.clear();
            shopperAttempts.clear();
            window = Instant.now().plusSeconds(300);
        }
        // A full table must not refuse everybody: a caller who invents many keys would lock out every other shopper
        // (audit F-06). Make room by dropping the key with the fewest attempts, so keys near their limit stay tracked.
        if (counters.size() >= capacity && !counters.containsKey(key)) evictLeastUsed(counters);
        if (counters.merge(key, 1, Integer::sum) > attempts)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }

    private static void evictLeastUsed(Map<String, Integer> counters) {
        String victim = null;
        int fewest = Integer.MAX_VALUE;
        for (var entry : counters.entrySet()) {
            if (entry.getValue() < fewest) {
                fewest = entry.getValue();
                victim = entry.getKey();
                if (fewest <= 1) break;
            }
        }
        if (victim != null) counters.remove(victim);
    }

    public boolean reserved(String email) { return platformEmail.equalsIgnoreCase(email); }

    public void request(String email) {
        if (!mail.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        throttle(email.toLowerCase(Locale.ROOT));
        enqueue(() -> issue(email));
    }

    public void enqueue(Runnable task) {
        // Perform the lookup as well as delivery off the request thread to avoid exposing account existence.
        try {
            queue.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException failure) {
                    LOG.error("Account email request failed. Check database and email delivery configuration. failure={}",
                            failure.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException busy) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // Bind the link to this purpose, pinned identity and current credential revision.
    private String platformHash(User owner, String token) {
        return AccessLinkService.hash("platform:" + owner.getId() + ":" + owner.getVersion() + ":"
                + owner.getEmail() + ":" + token);
    }

    public void requestPlatform(String email, Supplier<User> pinnedOwner) {
        if (!mail.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        throttle("platform:" + email.toLowerCase(Locale.ROOT));
        enqueue(() -> {
            if (!reserved(email)) return;
            User owner = pinnedOwner.get();
            String token = token();
            String hash = platformHash(owner, token);
            String recipient = tx.execute(status -> storeReset(owner, hash));
            if (recipient == null) return;
            try {
                mail.platformInvitation(recipient, token);
            } catch (RuntimeException failure) {
                db.update("update app_user set reset_hash=null, reset_expires_at=null where reset_hash=?", hash);
                throw failure;
            }
        });
    }

    public void resetPlatform(User owner, String token, String password) {
        String hash = platformHash(owner, token);
        if (!reserved(owner.getEmail()) || db.queryForList("""
                select id from app_user where id=? and reset_hash=? and reset_expires_at > current_timestamp
                """, Long.class, owner.getId(), hash).isEmpty()) throw new UnauthenticatedException();
        throttle(hash);
        if (password.codePointCount(0, password.length()) < 15 || password.equalsIgnoreCase(owner.getEmail())
                || encoder.matches(password, owner.getPasswordHash()))
            throw new BusinessRuleException("Choose a different password of at least 15 characters");
        screening.verify(password);
        String encoded = encoder.encode(password);
        tx.executeWithoutResult(status -> consumeReset(owner, hash, encoded));
        try {
            mail.platformConfirmation(owner.getEmail());
        } catch (RuntimeException failure) {
            LOG.error("Platform password changed but notification could not be sent.");
        }
    }

    private void issue(String email) {
        String token = token();
        String hash = AccessLinkService.hash(token);
        String recipient = tx.execute(status -> {
            var owner = eligible(email);
            if (owner == null) return null;
            var user = owner.getUser();
            return storeReset(user, hash);
        });
        if (recipient != null) {
            try {
                mail.invitation(recipient, token);
            } catch (RuntimeException failure) {
                db.update("update app_user set reset_hash=null, reset_expires_at=null where reset_hash=?", hash);
                throw failure;
            }
        }
    }

    String storeReset(com.webmall.identity.domain.User user, String hash) {
        int updated = db.update("""
                    update app_user set reset_hash=?, reset_expires_at=?
                    where id=? and version=? and (reset_expires_at is null or reset_expires_at <= ?)
                    """, hash, java.sql.Timestamp.from(Instant.now().plusSeconds(LIFETIME_SECONDS)), user.getId(),
                    user.getVersion(), java.sql.Timestamp.from(Instant.now().plusSeconds(LIFETIME_SECONDS - 60)));
        return updated == 1 ? user.getEmail() : null;
    }

    private CompanyUser eligible(String email) {
        if (reserved(email)) return null;
        var rows = memberships.findByUserEmailIgnoreCaseOrderByIdAsc(email);
        if (rows.size() != 1 || sessions.context(rows.get(0)).isEmpty()) return null;
        return rows.get(0);
    }

    private CompanyUser lookup(String hash) {
        em.clear();
        var emails = db.queryForList("select email from app_user where reset_hash=? and reset_expires_at > current_timestamp",
                String.class, hash);
        var owner = emails.size() == 1 ? eligible(emails.get(0)) : null;
        if (owner == null) throw new UnauthenticatedException();
        return owner;
    }

    public void reset(String token, String password) {
        String hash = AccessLinkService.hash(token);
        var invite = tx.execute(status -> {
            var owner = lookup(hash);
            var user = owner.getUser();
            return new AccessLinkService.Invitation(companies.getView(owner.getCompanyId()).displayName(),
                    user.getFullName(), user.getEmail());
        });
        throttle(hash);
        String encoded = encode(password, invite);
        tx.executeWithoutResult(status -> {
            var owner = lookup(hash);
            var user = owner.getUser();
            consumeReset(user, hash, encoded);
        });
        notifyChange(invite.email());
    }

    void consumeReset(com.webmall.identity.domain.User user, String hash, String encoded) {
        // One atomic consume. Incrementing the identity version also invalidates previous sessions.
        int updated = db.update("""
                update app_user set password_hash=?, reset_hash=null, reset_expires_at=null,
                    version=version+1, updated_at=current_timestamp
                where id=? and version=? and reset_hash=? and reset_expires_at > current_timestamp
                """, encoded, user.getId(), user.getVersion(), hash);
        if (updated != 1) throw new UnauthenticatedException();
    }

    public void change(CompanyContext context, String current, String password) {
        throttle("change:" + context.userId());
        var owner = tx.execute(status -> currentOwner(context));
        var user = owner.getUser();
        if (!encoder.matches(current, user.getPasswordHash()))
            throw new ForbiddenException("The current password is incorrect.");
        if (current.equals(password)) throw new BusinessRuleException("Choose a different password");
        var invite = new AccessLinkService.Invitation(companies.getView(context.companyId()).displayName(),
                context.fullName(), context.email());
        String encoded = encode(password, invite);
        tx.executeWithoutResult(status -> {
            var fresh = currentOwner(context);
            if (fresh.revision() != owner.revision()) throw new UnauthenticatedException();
            int changed = db.update("""
                    update app_user set password_hash=?, reset_hash=null, reset_expires_at=null,
                        version=version+1, updated_at=current_timestamp where id=? and version=?
                    """, encoded, context.userId(), user.getVersion());
            if (changed != 1) throw new UnauthenticatedException();
        });
        notifyChange(context.email());
    }

    private CompanyUser currentOwner(CompanyContext context) {
        em.clear();
        var owner = eligible(context.email());
        if (owner == null || !owner.getUser().getId().equals(context.userId())
                || !owner.getCompanyId().equals(context.companyId())) throw new UnauthenticatedException();
        return owner;
    }

    private void notifyChange(String email) {
        try {
            mail.confirmation(email);
        } catch (RuntimeException failure) {
            LOG.error("Password changed but notification could not be sent.");
        }
    }

    public String encode(String password, AccessLinkService.Invitation invite) {
        if (password.codePointCount(0, password.length()) < 8 || password.isBlank()
                || password.equalsIgnoreCase(invite.email()) || password.equalsIgnoreCase(invite.companyName())
                || password.equalsIgnoreCase(invite.merchantName()))
            throw new BusinessRuleException("Choose a different password");
        screening.verify(password);
        return encoder.encode(password);
    }
}
