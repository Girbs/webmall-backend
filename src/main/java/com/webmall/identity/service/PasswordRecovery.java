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

    private synchronized void throttle(String key) {
        if (!Instant.now().isBefore(window)) {
            requests.clear();
            window = Instant.now().plusSeconds(300);
        }
        if (requests.size() >= 500 || requests.merge(key, 1, Integer::sum) > 5)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }

    public void request(String email) {
        if (!mail.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        throttle(email.toLowerCase(Locale.ROOT));
        // Perform the lookup as well as delivery off the request thread to avoid exposing account existence.
        try {
            queue.execute(() -> {
                try {
                    issue(email);
                } catch (RuntimeException failure) {
                    LOG.error("Password recovery request failed. Check database and email delivery configuration.");
                }
            });
        } catch (RejectedExecutionException busy) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private void issue(String email) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = AccessLinkService.hash(token);
        String recipient = tx.execute(status -> {
            var owner = eligible(email);
            if (owner == null) return null;
            var user = owner.getUser();
            int updated = db.update("""
                    update app_user set reset_hash=?, reset_expires_at=?
                    where id=? and version=? and (reset_expires_at is null or reset_expires_at <= ?)
                    """, hash, java.sql.Timestamp.from(Instant.now().plusSeconds(LIFETIME_SECONDS)), user.getId(),
                    user.getVersion(), java.sql.Timestamp.from(Instant.now().plusSeconds(LIFETIME_SECONDS - 60)));
            return updated == 1 ? user.getEmail() : null;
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

    private CompanyUser eligible(String email) {
        if (platformEmail.equalsIgnoreCase(email)) return null;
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
            // One atomic consume. Incrementing the identity version also invalidates previous sessions.
            int updated = db.update("""
                    update app_user set password_hash=?, reset_hash=null, reset_expires_at=null,
                        version=version+1, updated_at=current_timestamp
                    where id=? and version=? and reset_hash=? and reset_expires_at > current_timestamp
                    """, encoded, user.getId(), user.getVersion(), hash);
            if (updated != 1) throw new UnauthenticatedException();
        });
        notifyChange(invite.email());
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
