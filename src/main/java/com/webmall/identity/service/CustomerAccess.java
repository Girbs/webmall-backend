package com.webmall.identity.service;

import com.webmall.identity.domain.Customer;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.identity.security.CustomerSessions;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.UnauthenticatedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class CustomerAccess {
    private final com.webmall.rewards.Rewards rewards;
    private final com.webmall.identity.repository.UserRepository users;
    private final Acquisition acquisition;
    private final CustomerService profiles;
    private final CustomerRepository customers;
    private final PasswordRecovery recovery;
    private final PasswordEncoder encoder;
    private final RecoveryMail mail;
    private final TransactionTemplate tx;
    private final JdbcTemplate db;

    public void limit(String key) { recovery.throttleCustomer(key, 5); }

    public void limitSource(String address) { recovery.throttleCustomer("source:" + address, 100); }

    /** Coupon review is limited per caller (the account, or the source address for a guest), so trying codes at speed is refused (audit F-06). */
    public void limitCodes(String caller) { recovery.throttleCustomer("codes:" + caller, 30); }

    public static class EmailUnavailable extends RuntimeException {}

    private void checkMail(String email) {
        if (!mail.customerEnabled()) {
            log.error("Customer email unavailable. Check WEBMALL_MARKETPLACE_ORIGIN, mail provider, sender and credentials.");
            throw new EmailUnavailable();
        }
        limit("mail:" + email);
    }

    private String encode(String password, String name, String email) {
        return recovery.encode(password, new AccessLinkService.Invitation("", name, email));
    }

    public void register(String email, String first, String last, String password, String referral) {
        checkMail(email);
        String encoded = encode(password, first + " " + last, email);
        if (recovery.reserved(email)) return;
        String token = recovery.token();
        // Complete registration before accepting the request. Only delivery runs on the mail queue.
        try {
            boolean created = Boolean.TRUE.equals(tx.execute(status -> {
                var c = profiles.createIfAbsent(email);
                if (c == null) return false;
                acquisition.attribute(c,referral,null);
                c.setAcquisitionSource("ONLINE_REGISTRATION");
                c.setConsentAt(Instant.now());
                var person = c.getUser();
                person.setFirstName(first);
                person.setLastName(last);
                person.setPasswordHash(encoded);
                c.setTermsAcceptedAt(Instant.now());
                issue(c, token);
                profiles.saveNew(c);
                return true;
            }));
            if (created) recovery.enqueue(() -> mail.customerLink(email, token, true));
        } catch (org.springframework.dao.DataIntegrityViolationException race) {
            if (customers.findByUserEmailIgnoreCase(email).isEmpty()) throw race;
        }
    }

    public void shopperAccess(long userId) {
        String token=recovery.token();
        String email=tx.execute(status -> {
            var person=users.findById(userId).orElseThrow(UnauthenticatedException::new);
            if(person.getIdentityProviderId()!=null || person.getPasswordHash()==null ||
                    recovery.reserved(person.getEmail()) || person.getStatus()!=com.webmall.shared.domain.RecordStatus.ACTIVE)
                throw new BusinessRuleException("This identity is not eligible for marketplace sign-in.");
            checkMail(person.getEmail());
            var c=customers.findByUserEmailIgnoreCase(person.getEmail()).orElseGet(()->{
                var profile=profiles.shopper();
                profile.setUser(person);
                profile.setAcquisitionSource("ONLINE_REGISTRATION");
                profile.setTermsAcceptedAt(Instant.now());
                profile.setConsentAt(Instant.now());
                return profile;
            });
            if (userId != c.getUser().getId() || !c.isActive() || c.getVerifiedAt()!=null)
                throw new BusinessRuleException("Check your existing marketplace profile.");
            issue(c,token);
            customers.save(c);
            return person.getEmail();
        });
        recovery.enqueue(()->mail.customerLink(email,token,true));
    }

    private void issue(Customer c, String token) {
        c.setVerificationHash(AccessLinkService.hash(token));
        c.setVerificationExpiresAt(Instant.now().plusSeconds(86400));
    }

    public void request(String email, boolean verification) {
        checkMail(email);
        recovery.enqueue(() -> {
            String token = recovery.token();
            String[] skipped = new String[1];
            String recipient = tx.execute(status -> {
                var c = customers.findByUserEmailIgnoreCase(email).orElse(null);
                if (c == null || recovery.reserved(email)) {
                    skipped[0] = "no customer account for this address";
                    return null;
                }
                if (!verification) {
                    if (!CustomerSessions.enabled(c)) {
                        skipped[0] = "the account cannot sign in";
                        return null;
                    }
                    String sent = recovery.storeReset(c.getUser(), AccessLinkService.hash(token));
                    if (sent == null) skipped[0] = "a reset link was already sent in the last minute";
                    return sent;
                }
                if (c.getVerifiedAt() != null) skipped[0] = "the account is already verified";
                else if (c.getVerificationHash() == null) skipped[0] = "the account has no pending verification";
                else if (!c.isActive()) skipped[0] = "the account is not active";
                if (skipped[0] != null) return null;
                issue(c, token);
                return c.getUser().getEmail();
            });
            // The caller always gets the same answer, so support learns the reason here (never the address).
            if (recipient == null) log.info("{} email not sent: {}", verification ? "Verification" : "Password reset", skipped[0]);
            else mail.customerLink(recipient, token, verification);
        });
    }

    // Require the signup password as well as mailbox control to prevent pre-registration hijacking.
    public void verify(String token, String password) {
        String hash = AccessLinkService.hash(token);
        limit("verify:" + hash);
        String email = tx.execute(status -> {
            var c = customers.findByVerificationHash(hash).orElseThrow(UnauthenticatedException::new);
            if (com.webmall.identity.security.CustomerContexts.of(c).isEmpty() || c.getVerifiedAt() != null || !Instant.now().isBefore(c.getVerificationExpiresAt())
                    || !encoder.matches(password, c.getUser().getPasswordHash())) throw new UnauthenticatedException();
            c.setVerifiedAt(Instant.now());
            customers.flush();
            rewards.verified(c.getUser().getId(),c.getId());
            c.setVerificationHash(null);
            c.setVerificationExpiresAt(null);
            return c.getUser().getEmail();
        });
        notice(email, true);
    }

    private void notice(String email, boolean welcome) {
        try {
            mail.customerNotice(email, welcome);
        } catch (RuntimeException failure) {
            log.error("Customer notification delivery failed after account update");
        }
    }

    public void reset(String token, String password) {
        String hash = AccessLinkService.hash(token);
        limit("reset:" + hash);
        String email = tx.execute(status -> {
            var matches = db.queryForList("select email from app_user where reset_hash=? and reset_expires_at>current_timestamp",
                    String.class, hash);
            if (matches.isEmpty()) throw new UnauthenticatedException();
            var user = customers.findByUserEmailIgnoreCase(matches.get(0)).filter(CustomerSessions::enabled)
                    .orElseThrow(UnauthenticatedException::new).getUser();
            recovery.consumeReset(user, hash, encode(password, user.getFullName(), user.getEmail()));
            return user.getEmail();
        });
        notice(email, false);
    }

    public void change(long id, String current, String password) {
        limit("change:" + id);
        String email = tx.execute(status -> {
            var user = customers.findById(id).filter(CustomerSessions::enabled)
                    .orElseThrow(UnauthenticatedException::new).getUser();
            if (!encoder.matches(current, user.getPasswordHash()) || password.equals(current))
                throw new BusinessRuleException("Check your current password and choose a different new password");
            String encoded = encode(password, user.getFullName(), user.getEmail());
            if (db.update("""
                    update app_user set password_hash=?,reset_hash=null,reset_expires_at=null,
                    version=version+1,updated_at=current_timestamp where id=? and version=?
                    """, encoded, user.getId(), user.getVersion()) != 1) throw new UnauthenticatedException();
            return user.getEmail();
        });
        notice(email, false);
    }
}
