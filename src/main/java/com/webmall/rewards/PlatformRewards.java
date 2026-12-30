package com.webmall.rewards;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Platform-owner reward administration. Callers authenticate the owner and pass the actor id. */
@Service
@Transactional
@RequiredArgsConstructor
public class PlatformRewards {
    private final JdbcClient db;
    private final Rewards rewards;

    public record Money(String currency,BigDecimal amount) {}
    public record Overview(long customersWithPoints,long pointsOutstanding,long pointsIssued30d,long pointsSpent30d,
                           long activeRules,long activePromotions,List<Money> voucherLiability,List<Money> platformFunding,
                           List<Money> pointsValue) {}
    public record CustomerRow(long id,String email,String name,long balance,boolean verified) {}
    public record Entry(long id,String email,long points,String reason,String reference,String ruleId,
                        Long orderId,String justification,Instant createdAt) {}
    public record Voucher(String code,String email,String creditType,String currency,BigDecimal faceValue,
                          BigDecimal balance,String status,Instant expiresAt,String memo,Instant issuedAt) {}
    public record Detail(CustomerRow customer,long earned,long redeemed,List<Entry> history,List<Voucher> vouchers) {}
    public record RuleRow(String id,String kind,String title,String code,String currency,Instant effectiveFrom,
                          Instant endsAt,long points,BigDecimal amount,BigDecimal minimum,boolean percentOff,
                          boolean compatible,int maxUses,Integer perCustomerLimit,String status,long issued,long used) {}

    private static String like(String text) {
        String clean=text==null?"":text.trim().toLowerCase(Locale.ROOT);
        return "%"+clean.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    }

    @Transactional(readOnly=true)
    public Overview overview() {
        var since=java.sql.Timestamp.from(Instant.now().minusSeconds(30L*86400));
        long holders=db.sql("select count(*) from app_user where reward_points_balance>0").query(Long.class).single();
        long outstanding=db.sql("select coalesce(sum(reward_points_balance),0) from app_user").query(Long.class).single();
        long issued=db.sql("select coalesce(sum(points),0) from reward_entry where points>0 and created_at>=?")
                .param(since).query(Long.class).single();
        long spent=db.sql("select coalesce(-sum(points),0) from reward_entry where points<0 and created_at>=?")
                .param(since).query(Long.class).single();
        long rules=db.sql("""
            select count(*) from reward_rule where kind<>'ADJUSTMENT' and effective_from<=current_timestamp
            and (ends_at is null or ends_at>current_timestamp)
            """).query(Long.class).single();
        long promotions=db.sql("""
            select count(*) from reward where enabled and starts_at<=current_timestamp
            and (ends_at is null or ends_at>current_timestamp)
            """).query(Long.class).single();
        var liability=db.sql("select currency,sum(balance) amount from wallet_credit where status='ACTIVE' group by currency order by currency")
                .query(Money.class).list();
        var funding=db.sql("""
            select currency,sum(committed_funding) amount from reward_reconciliation where committed_funding>0
            group by currency order by currency
            """).query(Money.class).list();
        return new Overview(holders,outstanding,issued,Math.max(0,spent),rules,promotions,liability,funding,
                pointsValue(outstanding));
    }

    // An estimate, not a liability: a point is priced when it is spent, at the conversion rate in force then, and a point
    // carries no currency. This values today's balance at today's rate in each currency that has one (audit F-16).
    private List<Money> pointsValue(long outstanding) {
        record Rate(String currency,long points,BigDecimal amount,Instant endsAt) {}
        var latest=new LinkedHashMap<String,Rate>();
        for(var rate:db.sql("""
                select currency,points,amount,ends_at from reward_rule where kind='POINTS_CONVERSION' and points>0
                and effective_from<=current_timestamp order by currency,effective_from desc
                """).query(Rate.class).list()) latest.putIfAbsent(rate.currency,rate);
        var now=Instant.now();
        return latest.values().stream().filter(rate->rate.endsAt==null || now.isBefore(rate.endsAt))
                .map(rate->new Money(rate.currency,rate.amount.multiply(BigDecimal.valueOf(outstanding))
                        .divide(BigDecimal.valueOf(rate.points),4,java.math.RoundingMode.HALF_UP))).toList();
    }

    private static final String ENTRIES="""
        select e.id,u.email,e.points,e.reason,e.reference,e.rule_id,e.order_id,e.justification,e.created_at
        from reward_entry e join app_user u on u.id=e.user_id
        """;
    private static final String VOUCHERS="""
        select c.code,u.email,c.credit_type,w.currency,w.face_value,w.balance,w.status,w.expires_at,c.memo,c.issued_at
        from reward_coupon c join wallet_credit w on w.code=c.code join app_user u on u.id=c.user_id
        """;
    private static final String CUSTOMER="""
        select c.id,u.email,trim(coalesce(u.first_name,'')||' '||coalesce(u.last_name,'')) name,
               u.reward_points_balance balance,c.verified_at is not null verified
        from customer c join app_user u on u.id=c.user_id
        """;

    @Transactional(readOnly=true)
    public List<CustomerRow> customers(String search) {
        String pattern=like(search);
        return db.sql(CUSTOMER+"""
            where lower(u.email) like ? escape '!' or lower(coalesce(u.first_name,'')||' '||coalesce(u.last_name,'')) like ? escape '!'
            order by c.id desc limit 25
            """).params(pattern,pattern).query(CustomerRow.class).list();
    }

    @Transactional(readOnly=true)
    public Detail customer(long id) {
        var row=db.sql(CUSTOMER+" where c.id=?").param(id).query(CustomerRow.class).optional()
                .orElseThrow(()->new NotFoundException("Customer",id));
        long user=db.sql("select user_id from customer where id=?").param(id).query(Long.class).single();
        long earned=db.sql("select coalesce(sum(points),0) from reward_entry where user_id=? and points>0")
                .param(user).query(Long.class).single();
        long redeemed=db.sql("""
            select coalesce(-sum(points),0) from reward_entry where user_id=? and reason in ('COUPON_CONVERSION','CHECKOUT','RESTORE')
            """).param(user).query(Long.class).single();
        var history=db.sql(ENTRIES+" where e.user_id=? order by e.id desc limit 100").param(user).query(Entry.class).list();
        var vouchers=db.sql(VOUCHERS+" where c.user_id=? order by c.issued_at desc limit 100").param(user).query(Voucher.class).list();
        return new Detail(row,earned,redeemed,history,vouchers);
    }

    @Transactional(readOnly=true)
    public List<Entry> ledger() {
        return db.sql(ENTRIES+" order by e.id desc limit 200").query(Entry.class).list();
    }

    @Transactional(readOnly=true)
    public List<Voucher> vouchers() {
        return db.sql(VOUCHERS+" order by c.issued_at desc limit 200").query(Voucher.class).list();
    }

    @Transactional(readOnly=true)
    public List<RuleRow> rules() {
        var now=Instant.now();
        return db.sql("""
            select r.id,r.kind,r.title,r.code,r.currency,r.effective_from,r.ends_at,r.points,r.amount,r.minimum,
              r.percent_off,r.compatible,r.max_uses,r.per_customer_limit,'' status,
              (select count(*) from reward_coupon k where k.rule_id=r.id and k.source not like 'checkout:%') issued,
              (select count(distinct d.order_id) from reward_redemption d join reward_coupon k on k.code=d.code
                 where k.rule_id=r.id and d.released_at is null) used
            from reward_rule r where r.kind<>'ADJUSTMENT' order by r.recorded_at desc limit 200
            """).query(RuleRow.class).list().stream().map(r->new RuleRow(r.id,r.kind,r.title,r.code,r.currency,
                r.effectiveFrom,r.endsAt,r.points,r.amount,r.minimum,r.percentOff,r.compatible,r.maxUses,
                r.perCustomerLimit,r.effectiveFrom.isAfter(now)?"Scheduled":r.endsAt!=null && !r.endsAt.isAfter(now)?"Ended":"Active",
                r.issued,r.used)).toList();
    }

    /** Ends a running rule now. Earlier purchases keep the rule they were priced under. */
    public void endRule(long actor,String id) {
        var title=db.sql("select title from reward_rule where id=? and kind<>'ADJUSTMENT' for update").param(id)
                .query(String.class).optional().orElseThrow(()->new NotFoundException("Reward rule",id));
        var now=java.sql.Timestamp.from(Instant.now());
        int changed=db.sql("""
            update reward_rule set ends_at=? where id=? and effective_from<? and (ends_at is null or ends_at>?)
            """).params(now,id,now,now).update();
        if(changed==0) throw new BusinessRuleException("Only a running rule can be ended.");
        rewards.audit(actor,"Reward rule ended",title+" · "+id);
    }

    public record Revoke(@NotBlank @Size(max=500) String reason) {}

    public void revoke(long actor,String code,Revoke request) {
        String reason=request.reason.trim();
        record State(Long revokedBy,String revokeReason) {}
        var state=db.sql("select revoked_by,revoke_reason from reward_coupon where code=? and credit_type is not null for update")
                .param(code).query(State.class).optional().orElseThrow(()->new NotFoundException("Voucher",code));
        if(state.revokedBy!=null) {
            if(state.revokedBy==actor && reason.equals(state.revokeReason)) return;
            throw new BusinessRuleException("This voucher has already been revoked.");
        }
        db.sql("update reward_coupon set revoked_at=current_timestamp,revoked_by=?,revoke_reason=? where code=?")
            .params(actor,reason,code).update();
        rewards.audit(actor,"Voucher revoked",code+" · "+reason);
    }

    public record Bulk(@NotNull UUID key,@NotEmpty @Size(max=100) List<@NotBlank @Email @Size(max=254) String> emails,
                       @NotNull @Pattern(regexp="GIFT|REFUND") String type,
                       @NotNull @Pattern(regexp="[A-Z]{3}") String currency,
                       @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal amount,
                       @NotBlank @Size(max=500) String reason,Instant expiresAt) {}

    /** One voucher per distinct customer. Each customer has a stable key derived from the batch key, so a retry repeats safely. */
    public int issue(long actor,Bulk batch) {
        var emails=new LinkedHashSet<String>();
        for(String email:batch.emails) emails.add(email.trim().toLowerCase(Locale.ROOT));
        for(String email:emails) rewards.grant(actor,new Rewards.Grant(
            UUID.nameUUIDFromBytes((batch.key+":"+email).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
            email,batch.type,batch.currency,batch.amount,batch.reason,batch.expiresAt));
        return emails.size();
    }


}
