package com.webmall.realestate;

import com.webmall.identity.service.AccessLinkService;
import com.webmall.identity.service.PasswordRecovery;
import com.webmall.identity.service.RecoveryMail;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CustomerContextHolder;
import com.webmall.shared.security.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Broker recommendations. An existing, verified customer receives them immediately. A prospect gets one invitation per
 * company: the recommendations wait as PENDING until that person signs in with the same verified email and presents the
 * single-use, expiring token. Brokers always get the same answer, so the endpoint cannot be used to probe for accounts.
 */
@RestController
@Transactional
public class PropertyRecommendations {
    private static final Logger log = LoggerFactory.getLogger(PropertyRecommendations.class);
    public static final int PER_SENDER_RECIPIENTS = 30, PER_COMPANY_RECIPIENTS = 200, PER_SENDER_INVITATIONS = 10;
    public static final String RECOMMEND = "/webmall/api/v1/merchants/me/property-recommendations";
    public static final String CLAIM = "/webmall/api/v1/customers/me/properties/invitations/claim";

    private final JdbcClient db;
    private final AccessPolicy access;
    private final PasswordRecovery recovery;
    private final RecoveryMail mail;

    PropertyRecommendations(JdbcClient db, AccessPolicy access,
                            PasswordRecovery recovery, RecoveryMail mail) {
        this.db = db;
        this.access = access;
        this.recovery = recovery;
        this.mail = mail;
    }

    public record Request(@NotEmpty @Size(max = 10) List<@NotNull Long> propertyIds,
                          @NotBlank @Size(max = 254) @Email String email, @Size(max = 500) String message) {}
    public record Result(int recommended) {}
    public record Claim(@NotBlank @Size(max = 100) String token) {}
    public record Claimed(int claimed) {}
    private record Customer(long id, boolean emails) {}

    @PostMapping(RECOMMEND)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result recommend(@Valid @RequestBody Request request) {
        CompanyContext ctx = access.requirePermission(Permission.PROPERTY_MANAGE);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        var ids = new LinkedHashSet<>(request.propertyIds());
        // One company at a time: the daily limits below are counted from rows this transaction then adds.
        db.sql("select id from company where id=? for update").param(ctx.companyId()).query(Long.class).single();
        var titles = publishedTitles(ctx.companyId(), ids);
        if (titles.size() != ids.size()) throw new BusinessRuleException("Recommend only your own published properties");
        if (recovery.reserved(email)) return new Result(0);
        var customer = verifiedCustomer(email);
        // A verified account already proves control of the mailbox, so earlier pending recommendations become visible.
        if (customer != null)
            db.sql("update property_recommendation set customer_id=?,status='ACTIVE' where recipient_email=? and status='PENDING'")
                    .params(customer.id(), email).update();
        limits(ctx, email, customer == null);
        List<Long> created = new ArrayList<>();
        for (long id : ids) {
            if (db.sql("select count(*) from property_recommendation where product_id=? and recipient_email=?").params(id, email)
                    .query(Integer.class).single() > 0) continue;
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            db.sql("""
                insert into property_recommendation(product_id,company_id,sender_user_id,recipient_email,customer_id,message,status)
                values (?,?,?,?,?,?,?)
                """).params(id, ctx.companyId(), ctx.userId(), email, customer == null ? null : customer.id(),
                    PropertyForm.blank(request.message()), customer == null ? "PENDING" : "ACTIVE").update(keys, "id");
            created.add(keys.getKey().longValue());
        }
        if (!created.isEmpty()) deliver(ctx, email, customer, request.message(), titles, created.get(0));
        log.info("Property recommendation company={} sender={} properties={} recipientKnown={}", ctx.companyId(), ctx.userId(),
                created.size(), customer != null);
        return new Result(created.size());
    }

    // ---- helpers ----

    private Map<Long, String> publishedTitles(long company, Collection<Long> ids) {
        var titles = new LinkedHashMap<Long, String>();
        db.sql("""
            select p.id,p.name from product p join property_detail d on d.product_id=p.id
            where p.company_id=:company and p.id in (:ids) and d.listing_status='PUBLISHED' and d.availability in ('AVAILABLE','RESERVED')
            order by p.id
            """).param("company", company).param("ids", ids).query((rs, i) -> Map.entry(rs.getLong(1), rs.getString(2)))
                .list().forEach(row -> titles.put(row.getKey(), row.getValue()));
        return titles;
    }

    /** Only a verified, active customer account counts as an existing customer. */
    private Customer verifiedCustomer(String email) {
        return db.sql("""
            select c.id,c.property_emails from customer c join app_user u on u.id=c.user_id
            where lower(u.email)=? and c.verified_at is not null and c.status='ACTIVE' and u.status='ACTIVE'
            """).param(email).query((rs, i) -> new Customer(rs.getLong(1), rs.getBoolean(2))).optional().orElse(null);
    }

    /** Daily ceilings keep the feature from working as a bulk mailer. Re-sending to a known recipient is not counted. */
    private void limits(CompanyContext ctx, String email, boolean invitation) {
        var since = Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS));
        if (count("select count(distinct recipient_email) from property_recommendation where sender_user_id=? and created_at>? and recipient_email<>?",
                ctx.userId(), since, email) >= PER_SENDER_RECIPIENTS
            || count("select count(distinct recipient_email) from property_recommendation where company_id=? and created_at>? and recipient_email<>?",
                ctx.companyId(), since, email) >= PER_COMPANY_RECIPIENTS)
            throw new BusinessRuleException("Daily recommendation limit reached. Try again tomorrow.");
        if (invitation && count("select count(*) from property_invitation where sender_user_id=? and sent_at>?",
                ctx.userId(), since) >= PER_SENDER_INVITATIONS)
            throw new BusinessRuleException("Daily invitation limit reached. Try again tomorrow.");
    }

    private int count(String sql, Object... params) {
        return db.sql(sql).params(params).query(Integer.class).single();
    }

    // ---- delivery and claim ----

    private void deliver(CompanyContext ctx, String email, Customer customer, String note, Map<Long, String> titles, long first) {
        String agency = db.sql("select display_name from company where id=?").param(ctx.companyId()).query(String.class).single();
        boolean newcomer = customer == null;
        String token = newcomer ? invitation(ctx, email) : null;
        // A customer who turned property emails off still sees the recommendation in the account.
        if (newcomer ? token == null : !customer.emails()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    recovery.enqueue(() -> mail.propertyRecommendation(email, agency, ctx.fullName(), note,
                            new ArrayList<>(titles.values()), token, newcomer, first));
                } catch (RuntimeException busy) {
                    log.warn("Property recommendation email could not be queued");
                }
            }
        });
    }

    /**
     * One invitation per company and recipient. A live link is not re-issued within ten minutes (only its hash is
     * stored, so it cannot be mailed twice); an expired or used one is replaced. Returns null when nothing is sent.
     */
    private String invitation(CompanyContext ctx, String email) {
        var existing = db.sql("select id,used_at is null and expires_at>current_timestamp,sent_at from property_invitation where company_id=? and email=? for update")
                .params(ctx.companyId(), email).query((rs, i) -> new Object[]{rs.getLong(1), rs.getBoolean(2), rs.getTimestamp(3).toInstant()})
                .optional().orElse(null);
        if (existing != null && (Boolean) existing[1] && ((Instant) existing[2]).isAfter(Instant.now().minus(10, ChronoUnit.MINUTES)))
            return null;
        String token = recovery.token();
        var expires = Timestamp.from(Instant.now().plus(7, ChronoUnit.DAYS));
        if (existing == null) {
            db.sql("insert into property_invitation(company_id,email,token_hash,sender_user_id,expires_at) values (?,?,?,?,?)")
                    .params(ctx.companyId(), email, AccessLinkService.hash(token), ctx.userId(), expires).update();
        } else {
            db.sql("update property_invitation set token_hash=?,sender_user_id=?,sent_at=current_timestamp,expires_at=?,used_at=null where id=?")
                    .params(AccessLinkService.hash(token), ctx.userId(), expires, existing[0]).update();
        }
        return token;
    }

    /**
     * Attaches the pending recommendations to the signed-in customer. The token proves the link reached this mailbox and
     * the verified account email must equal the invited address, so a forwarded link cannot hand the list to someone else.
     */
    @PostMapping(CLAIM)
    public Claimed claim(@Valid @RequestBody Claim request) {
        var me = CustomerContextHolder.require();
        recovery.throttleCustomer("property-claim:" + me.customerId(), 10);
        if (count("select count(*) from customer where id=? and verified_at is not null", me.customerId()) == 0)
            throw new BusinessRuleException("Verify your email address first.");
        var invite = db.sql("""
            select id,email from property_invitation where token_hash=? and used_at is null and expires_at>current_timestamp for update
            """).param(AccessLinkService.hash(request.token().trim()))
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2)}).optional().orElse(null);
        String email = me.email().toLowerCase(Locale.ROOT);
        if (invite == null || !email.equals(((String) invite[1]).toLowerCase(Locale.ROOT)))
            throw new BusinessRuleException("Invalid or expired invitation.");
        db.sql("update property_invitation set used_at=current_timestamp where id=?").param(invite[0]).update();
        int claimed = db.sql("update property_recommendation set customer_id=?,status='ACTIVE' where recipient_email=? and status='PENDING'")
                .params(me.customerId(), email).update();
        return new Claimed(claimed);
    }

    public record Preference(boolean emails) {}

    @GetMapping("/webmall/api/v1/customers/me/properties/preferences")
    @Transactional(readOnly = true)
    public Preference preference() {
        long me = CustomerContextHolder.require().customerId();
        return new Preference(db.sql("select property_emails from customer where id=?").param(me).query(Boolean.class).single());
    }

    @PutMapping("/webmall/api/v1/customers/me/properties/preferences")
    public void preferences(@RequestBody Preference preference) {
        long me = CustomerContextHolder.require().customerId();
        db.sql("update customer set property_emails=? where id=?").params(preference.emails(), me).update();
    }
}
