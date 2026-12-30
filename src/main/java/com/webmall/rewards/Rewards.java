package com.webmall.rewards;

import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class Rewards {
    private final JdbcClient db;
    @org.springframework.beans.factory.annotation.Value("${WEBMALL_MARKETPLACE_ORIGIN:}")
    private String origin;

    public record Rule(@NotBlank @Size(max=80) String id,
        @NotNull @Pattern(regexp="REFERRAL_REWARD|POINTS_CONVERSION|WELCOME|PROMOTION") String kind,
        @NotNull @Pattern(regexp="[A-Z]{3}") String currency, @NotNull Instant effectiveFrom, Instant endsAt,
        @PositiveOrZero long points, @NotNull @PositiveOrZero @Digits(integer=15,fraction=4) BigDecimal amount,
        @NotNull @PositiveOrZero BigDecimal minimum, @Positive BigDecimal cap, boolean percentOff,
        boolean compatible, @Positive int maxUses, @NotBlank @Size(max=120) String title,
        @Pattern(regexp="[A-Z0-9_-]{3,48}") String code, @NotBlank @Size(max=80) String approvedBy,
        @Pattern(regexp="ONLINE|IN_STORE|BOTH") String channel) {
        public Rule { if(channel==null) channel="ONLINE"; }
    }

    // Every refusal says what was wrong and is recorded for support. The log carries the reason only: no email, no code
    // and no card detail, because a shopper's code is a secret and an email is personal data (audit F-12).
    private static BusinessRuleException refusal(String message) {
        log.info("Rewards refused: {}",message);
        return new BusinessRuleException(message);
    }

    private static void check(boolean ok,String message) {
        if (!ok) throw refusal(message);
    }

    public record Adjustment(@NotNull UUID key,@NotBlank @Email @Size(max=254) String email,
                             @Min(-10000000) @Max(10000000) long points,@NotBlank @Size(max=500) String reason) {}
    public record CustomerBalance(long customerId,long balance,long earned,long redeemed) {}

    public CustomerBalance adjust(long actor,Adjustment a) {
        check(a.points!=0,"Enter a number of points other than zero.");
        record Account(long id,long userId) {}
        var account=db.sql("""
            select c.id,c.user_id from customer c join app_user u on c.user_id=u.id
            where lower(u.email)=lower(?) and c.verified_at is not null and u.status='ACTIVE'
            """).param(a.email.trim()).query(Account.class).optional()
            .orElseThrow(()->refusal("Select an active verified customer."));
        long user=account.userId;
        long before=lock(user);
        String reference=a.key.toString();
        var prior=db.sql("""
            select id from reward_entry where user_id=? and reference=? and reason='ADJUSTMENT'
            """).params(user,reference).query(Long.class).optional();
        if(prior.isPresent()) {
            check(db.sql("select count(*) from reward_entry where id=? and issued_by=? and points=? and justification=?")
                    .params(prior.get(),actor,a.points,a.reason.trim()).query(Long.class).single()==1,
                    "This request key was already used for a different adjustment.");
        } else {
            if(before+a.points<0) throw refusal("Insufficient available points.");
            move(user,a.points,"ADJUSTMENT",reference,"platform-adjustment",null);
            db.sql("update reward_entry set issued_by=?,justification=? where user_id=? and reference=? and reason='ADJUSTMENT'")
                .params(actor,a.reason.trim(),user,reference).update();
            audit(actor,"Points adjustment","Customer #"+account.id+" · "+a.points+" points · "+a.reason.trim());
        }
        return db.sql("""
            select c.id customer_id,u.reward_points_balance balance,
            coalesce(sum(case when e.points>0 then e.points else 0 end),0) earned,
            coalesce(sum(case when e.reason in ('COUPON_CONVERSION','CHECKOUT','RESTORE') then -e.points else 0 end),0) redeemed
            from customer c join app_user u on u.id=c.user_id left join reward_entry e on e.user_id=c.user_id
            where c.id=? group by c.id,u.reward_points_balance
            """).param(account.id).query(CustomerBalance.class).single();
    }

    public record Setting(@NotNull UUID key,@NotBlank @Size(max=120) String title,
            @NotNull @Pattern(regexp="PROMOTION|POINTS_CONVERSION|ORDER_COMPLETED|REFERRAL_REWARD|WELCOME|REGISTRATION|FIRST_PURCHASE") String kind,
            @NotNull @Pattern(regexp="[A-Z]{3}") String currency,
            @PositiveOrZero @Max(1000000) long points,
            @NotNull @Digits(integer=10,fraction=4) @PositiveOrZero BigDecimal amount,
            @NotNull @Digits(integer=10,fraction=4) @PositiveOrZero BigDecimal minimum,
            @Pattern(regexp="[A-Z0-9_-]{3,48}") String code, boolean percentOff,boolean compatible,
            @Positive int maxUses,@NotNull Instant start,Instant end,@Positive @Max(1000) Integer perCustomerLimit,
            @Positive @Digits(integer=10,fraction=4) BigDecimal cap) {}

    public void configure(long actor,Setting s) {
        boolean promo=s.kind.equals("PROMOTION");
        boolean earn=Set.of("ORDER_COMPLETED","REGISTRATION","FIRST_PURCHASE").contains(s.kind);
        check(promo==(s.code!=null),"A promotion needs a code, and no other kind of rule takes one.");
        check(promo || s.maxUses==1,"Only a coupon code can be used more than once.");
        check(!s.percentOff || promo,"Only a coupon code can be a percentage.");
        check(promo || s.kind.equals("WELCOME") ? s.points==0 : s.points>0,
                "A coupon code or welcome rule carries no points, and any other rule needs a points value.");
        check(!earn || s.amount.signum()==0,"An earning rule is set in points, so leave the amount at zero.");
        check(promo || s.perCustomerLimit==null,"A per-customer limit applies to coupon codes only.");
        // A percentage code made here is funded by Webmall, so it must state the most one use can cost (audit F-05).
        check(!s.percentOff || s.cap!=null,"A percentage code needs a cap: the most one use can discount.");
        check(s.cap==null || s.percentOff,"A cap applies to percentage codes only.");
        boolean fresh=db.sql("select count(*) from reward_rule where id=?").param(s.key.toString()).query(Long.class).single()==0;
        publish(new Rule(s.key.toString(),s.kind,s.currency,s.start,s.end,s.points,s.amount,s.minimum,s.cap,
            s.percentOff,s.compatible,s.maxUses,s.title,s.code,Long.toString(actor),"ONLINE"));
        if(fresh && s.perCustomerLimit!=null)
            db.sql("update reward_rule set per_customer_limit=? where id=?").params(s.perCustomerLimit,s.key.toString()).update();
        if(fresh) audit(actor,"Reward rule",s.kind+" · "+s.title+" · "+s.currency);
    }

    // Platform-wide actions have no single merchant, so the audit row carries no company.
    public void audit(long actor,String action,String details) {
        db.sql("insert into platform_audit(actor_id,company_id,action,details) values(?,null,?,?)")
            .params(actor,action,details.length()>500?details.substring(0,500):details).update();
    }

    public List<Rule> settings() {
        return db.sql("select * from reward_rule where kind<>'ADJUSTMENT' order by recorded_at desc limit 200").query(Rule.class).list();
    }

    // Caller holds the order lock. Earn only on completed, fully paid, net merchandise.
    public void completed(com.webmall.sales.domain.SalesOrder order,BigDecimal received) {
        if(order.getCustomerId()==null || !"COMPLETED".equals(order.getStage()) ||
                order.getTotal().signum()<=0 || received.compareTo(order.getTotal())<0) return;
        var rule=atPurchase("ORDER_COMPLETED",order.getCurrency(),order.getPlacedAt());
        var account=db.sql("select user_id from customer where id=? and verified_at is not null and user_id is not null")
                .param(order.getCustomerId()).query(Long.class).optional();
        if(account.isEmpty()) return;
        long user=account.get();
        db.sql("select id from app_user where id=? for update").param(user).query(Long.class).single();
        if(db.sql("select count(*) from reward_entry where order_id=? and reason='PURCHASE'")
            .param(order.getId()).query(Long.class).single()>0) return;
        var basis=order.getTotal().subtract(order.getTaxTotal());
        if(basis.signum()<=0) return;
        atPurchase("FIRST_PURCHASE",order.getCurrency(),order.getPlacedAt()).ifPresent(first->{
            if(basis.compareTo(first.minimum)>=0 && db.sql("""
                select count(*) from sales_order o where o.customer_id=? and o.id<>? and o.stage='COMPLETED'
                and o.total>0 and (select sum(p.amount) from payment p where p.order_id=o.id and p.status='RECEIVED')>=o.total
                """).params(order.getCustomerId(),order.getId()).query(Long.class).single()==0 &&
                db.sql("select count(*) from reward_entry where user_id=? and reason='FIRST_PURCHASE'")
                    .param(user).query(Long.class).single()==0)
                move(user,first.points,"FIRST_PURCHASE","first",first.id,order.getId());
        });
        if(rule.isEmpty() || basis.compareTo(rule.get().minimum)<0) return;
        long points=basis.multiply(BigDecimal.valueOf(rule.get().points)).setScale(0,RoundingMode.DOWN).longValueExact();
        if(points==0) return;
        move(user,points,"PURCHASE",order.getId().toString(),rule.get().id,order.getId());
        db.sql("update reward_entry set earning_basis=? where order_id=? and reason='PURCHASE'")
            .params(basis,order.getId()).update();
    }

    public void publish(Rule r) {
        boolean promo=r.kind.equals("PROMOTION");
        check(promo==(r.code!=null),"A promotion needs a code, and no other kind of rule takes one.");
        check(!r.percentOff || r.amount.compareTo(BigDecimal.valueOf(100))<=0,"A percentage cannot be more than 100.");
        check(r.endsAt==null || r.endsAt.isAfter(r.effectiveFrom),"The end must come after the start.");
        check(!r.kind.equals("POINTS_CONVERSION") || (!r.percentOff && r.points>0),
                "A conversion rule is a fixed amount for a number of points.");
        check(Set.of("REFERRAL_REWARD","ORDER_COMPLETED","REGISTRATION","FIRST_PURCHASE").contains(r.kind) ? r.points>0 : r.amount.signum()>0,
                "An earning rule needs points, and any other rule needs an amount above zero.");
        check(promo || (r.maxUses==1 && r.channel.equals("ONLINE")),"Only a coupon code can be used more than once or in store.");
        var previous=db.sql("select * from reward_rule where id=?").param(r.id).query(Rule.class).optional();
        if(previous.isPresent()) {
            var old=previous.get();
            check(old.kind.equals(r.kind) && old.currency.equals(r.currency) && old.effectiveFrom.equals(r.effectiveFrom)
                    && Objects.equals(old.endsAt,r.endsAt) && old.points==r.points && old.amount.compareTo(r.amount)==0
                    && old.minimum.compareTo(r.minimum)==0 && Objects.compare(old.cap,r.cap,Comparator.nullsFirst(BigDecimal::compareTo))==0
                    && old.percentOff==r.percentOff && old.compatible==r.compatible && old.maxUses==r.maxUses
                    && old.channel.equals(r.channel) && old.title.equals(r.title) && Objects.equals(old.code,r.code) && old.approvedBy.equals(r.approvedBy),
                    "A rule with this id already exists with different terms.");
            return;
        }
        db.sql("""
            insert into reward_rule(id,kind,currency,effective_from,ends_at,points,amount,minimum,cap,percent_off,
              compatible,max_uses,title,code,approved_by,channel) values(:id,:kind,:currency,:effectiveFrom,:endsAt,:points,
              :amount,:minimum,:cap,:percentOff,:compatible,:maxUses,:title,:code,:approvedBy,:channel)
            """).paramSource(new org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource(r) {
                @Override public Object getValue(String name) {
                    Object value=super.getValue(name);
                    return value instanceof Instant at ? java.sql.Timestamp.from(at) : value;
                }
            }).update();
        if(promo) db.sql("insert into reward_coupon(code,rule_id,source) values(?,?,'PROMOTION')").params(r.code,r.id).update();
    }

    private Optional<Rule> atPurchase(String kind,String currency,Instant placed) {
        var stamp=java.sql.Timestamp.from(placed);
        return db.sql("""
            select * from reward_rule where kind=? and currency=? and effective_from<=? and recorded_at<=?
            order by effective_from desc limit 1
            """).params(kind,currency,stamp,stamp).query(Rule.class).optional()
                .filter(rule->rule.endsAt==null || placed.isBefore(rule.endsAt));
    }

    private Optional<Rule> active(String kind,String currency,Instant at) {
        return db.sql("""
            select * from reward_rule where kind=? and currency=? and effective_from<=?
            order by effective_from desc limit 1
            """).params(kind,currency,java.sql.Timestamp.from(at)).query(Rule.class).optional()
                .filter(r->r.endsAt==null || at.isBefore(r.endsAt));
    }

    private void issue(long user,String rule,String source) {
        db.sql("insert into reward_coupon(code,rule_id,user_id,source) values(?,?,?,?)")
                .params(UUID.randomUUID().toString().toUpperCase(Locale.ROOT),rule,user,source).update();
    }

    public void verified(long user,long customer) {
        db.sql("""
            select id from reward_rule where kind='WELCOME' and effective_from<=current_timestamp
            order by effective_from desc,id limit 1
            """).query(String.class).optional().ifPresent(id->{
                var rule=db.sql("select * from reward_rule where id=?").param(id).query(Rule.class).single();
                if(rule.endsAt==null || rule.endsAt.isAfter(Instant.now())) issue(user,id,"WELCOME");
            });
        db.sql("""
            select * from reward_rule where kind='REGISTRATION' and effective_from<=current_timestamp
            and (ends_at is null or ends_at>current_timestamp) order by effective_from desc,id limit 1
            """).query(Rule.class).optional().ifPresent(rule->{
                lock(user);
                if(db.sql("select count(*) from reward_entry where user_id=? and reason='REGISTRATION'")
                    .param(user).query(Long.class).single()==0)
                    move(user,rule.points,"REGISTRATION","signup",rule.id,null);
            });
        qualify(customer);
    }

    private void move(long user,long points,String reason,String reference,String rule,Long order) {
        check(db.sql("update app_user set reward_points_balance=reward_points_balance+? where id=? and reward_points_balance+?>=0")
                .params(points,user,points).update()==1,"The points balance cannot go below zero.");
        db.sql("insert into reward_entry(user_id,points,reason,reference,rule_id,order_id) values(:u,:p,:t,:ref,:r,:o)")
                .param("u",user).param("p",points).param("t",reason).param("ref",reference).param("r",rule).param("o",order).update();
    }

    public void qualify(Long customer) {
        if(customer==null) return;
        var ref=db.sql("""
            select referred_by from customer where id=? and verified_at is not null and referred_by is not null
            and user_id<>referred_by for update
            """).param(customer).query(Long.class).optional();
        if(ref.isEmpty()) return;
        long user=ref.get();
        String key=customer.toString();
        if(db.sql("select count(*) from reward_entry where user_id=? and reason='REFERRAL_REWARD' and reference=?")
                .params(user,key).query(Long.class).single()>0) return;
        record Sale(long id,String currency,BigDecimal total) {}
        var sales=db.sql("""
            select o.id,o.currency,o.total from sales_order o where o.customer_id=? and o.status='SHIPPED' and o.total>0
            and (select sum(p.amount) from payment p where p.order_id=o.id and p.status='RECEIVED')>=o.total
            and exists(select 1 from shipment s where s.order_id=o.id)
            and not exists(select 1 from shipment s where s.order_id=o.id and s.status<>'DELIVERED')
            order by o.placed_at,o.id
            """).param(customer).query(Sale.class).list();
        for(var sale:sales) {
            var rule=active("REFERRAL_REWARD",sale.currency,Instant.now());
            if(rule.isPresent() && sale.total.compareTo(rule.get().minimum)>=0) {
                move(user,rule.get().points,"REFERRAL_REWARD",key,rule.get().id,sale.id);
                return;
            }
        }
    }

    private void reverseBonus(long order) {
        reverseBonus(order,null,null,null);
    }

    // A void refuses when the bonus was spent. A refund (actor not null) stands, because the money has already gone
    // back: it takes what is left of the bonus and flags the rest for platform support (audit F-08).
    private void reverseBonus(long order,Long actor,String key,Long company) {
        record Bonus(long userId,long points,String ruleId) {}
        db.sql("""
            select user_id,points,rule_id from reward_entry where order_id=? and reason='FIRST_PURCHASE'
            and not exists(select 1 from reward_entry where order_id=? and reason='BONUS_VOID')
            """).params(order,order).query(Bonus.class).optional().ifPresent(b->{
                long available=lock(b.userId);
                long take=b.points;
                if(available<b.points) {
                    if(actor==null) throw refusal("Bonus points already spent. Contact support.");
                    take=available;
                    long shortfall=b.points-available;
                    log.info("Rewards refund shortfall: {} bonus points",shortfall);
                    db.sql("insert into platform_audit(actor_id,company_id,action,details) values(?,?,?,?)")
                        .params(actor,company,"Points shortfall on refund",
                            "order #"+order+" · "+shortfall+" bonus points could not be taken back, the customer had spent them · refund "+key)
                        .update();
                }
                if(take>0) move(b.userId,-take,"BONUS_VOID",Long.toString(order),b.ruleId,order);
            });
    }

    public void reverse(long order) {
        reverseBonus(order);
        record Earned(long userId,long points,String ruleId) {}
        db.sql("""
            select user_id,points,rule_id from reward_entry where order_id=? and reason='PURCHASE'
            and not exists(select 1 from reward_entry where order_id=? and reason='PURCHASE_VOID')
            """).params(order,order).query(Earned.class).optional().ifPresent(e -> {
                if(lock(e.userId)<e.points) throw refusal("Earned points have been spent. Review this payment with the platform.");
                move(e.userId,-e.points,"PURCHASE_VOID",Long.toString(order),e.ruleId,order);
            });
        record Award(long userId,long points,String ruleId,String reference) {}
        db.sql("""
            select user_id,points,rule_id,reference from reward_entry where order_id=? and reason='REFERRAL_REWARD'
            and not exists(select 1 from reward_entry where order_id=? and reason='REVERSAL')
            """).params(order,order).query(Award.class).optional().ifPresent(a->{
                long balance=lock(a.userId);
                move(a.userId,-Math.min(balance,a.points),"REVERSAL",a.reference,a.ruleId,order);
            });
    }

    private long lock(long user) {
        return db.sql("select reward_points_balance from app_user where id=? and status='ACTIVE' for update")
                .param(user).query(Long.class).single();
    }

    public void convert(long user,String currency,UUID key) {
        long balance=lock(user);
        String ref=key.toString();
        if(db.sql("select count(*) from reward_entry where user_id=? and reason='COUPON_CONVERSION' and reference=?")
                .params(user,ref).query(Long.class).single()>0) return;
        var rule=active("POINTS_CONVERSION",currency,Instant.now()).orElseThrow(()->refusal("Conversion unavailable."));
        if(balance<rule.points) throw refusal("Insufficient reward points.");
        move(user,-rule.points,"COUPON_CONVERSION",ref,rule.id,null);
        issue(user,rule.id,ref);
    }

    public record Grant(@NotNull UUID key,@NotBlank @Email @Size(max=254) String email,
                        @NotNull @Pattern(regexp="GIFT|REFUND") String type,
                        @NotNull @Pattern(regexp="[A-Z]{3}") String currency,
                        @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal amount,
                        @NotBlank @Size(max=500) String reason,Instant expiresAt) {
        public Grant(UUID key,String email,String type,String currency,BigDecimal amount,String reason) {
            this(key,email,type,currency,amount,reason,null);
        }
    }
    public record Credit(String code,String creditType,String currency,BigDecimal faceValue,BigDecimal balance,
                         String status,Instant expiresAt) {}

    public void grant(long actor,Grant grant) {
        long user=db.sql("""
            select u.id from app_user u join customer c on c.user_id=u.id
            where lower(u.email)=lower(?) and c.verified_at is not null and u.status='ACTIVE'
            """).param(grant.email.trim()).query(Long.class).optional()
            .orElseThrow(()->refusal("Select an active verified customer."));
        lock(user);
        String source="credit-"+grant.key;
        if(db.sql("select count(*) from reward_coupon where source=?").param(source).query(Long.class).single()>0) {
            check(db.sql("""
                select count(*) from reward_coupon where source=? and user_id=? and operator_id=? and credit_type=?
                and credit_currency=? and face_value=? and memo=?
                """).params(source,user,actor,grant.type,grant.currency,grant.amount,grant.reason.trim())
                    .query(Long.class).single()==1,"This request key was already used for a different voucher.");
            return;
        }
        check(grant.expiresAt==null || grant.expiresAt.isAfter(Instant.now()),"The expiry must be in the future.");
        db.sql("""
            insert into reward_coupon(code,rule_id,user_id,source,credit_type,credit_currency,face_value,operator_id,memo,expires_at)
            values(?,'platform-adjustment',?,?,?,?,?,?,?,?)
            """).params(grant.type+"-"+UUID.randomUUID().toString().toUpperCase(Locale.ROOT),user,source,grant.type,grant.currency,grant.amount,actor,
                grant.reason.trim(),grant.expiresAt==null?null:java.sql.Timestamp.from(grant.expiresAt)).update();
        audit(actor,"Voucher issued",grant.type+" · "+grant.amount.stripTrailingZeros().toPlainString()+" "+grant.currency
            +" · user #"+user+" · "+grant.reason.trim());
    }

    public record Rate(String id,String currency,long points,BigDecimal amount) {}
    public record Wallet(String referralCode,String link,long balance,List<Map<String,Object>> history,
                         List<Map<String,Object>> coupons,List<Rate> rates,List<Credit> credits,long pending) {}
    public Wallet wallet(long user) {
        String code=db.sql("select referral_code from app_user where id=?").param(user).query(String.class).single();
        return new Wallet(code,origin.startsWith("https://")?origin.replaceFirst("/$","")+"/create-account?ref="+code:null,
            db.sql("select reward_points_balance from app_user where id=?").param(user).query(Long.class).single(),
            db.sql("select points,reason,created_at from reward_entry where user_id=? order by id desc limit 100")
                    .param(user).query().listOfRows(),
            db.sql("""
                select c.code,r.title,r.channel,r.amount,r.percent_off,r.currency,r.ends_at,r.minimum,
                case when (select count(distinct coalesce(o.group_reference,cast(o.id as varchar))) from reward_redemption d join sales_order o on o.id=d.order_id
                    where d.code=c.code and d.released_at is null)>=r.max_uses then 'Redeemed'
                    when r.ends_at<=current_timestamp then 'Expired' else 'Available' end as state
                from reward_coupon c join reward_rule r on r.id=c.rule_id
                where c.credit_type is null and c.source not like 'checkout:%' and (c.user_id=? or c.user_id is null) and r.effective_from<=current_timestamp order by c.issued_at desc limit 100
                """).param(user).query().listOfRows(),
            db.sql("""
                select r.id,r.currency,r.points,r.amount from reward_rule r where kind='POINTS_CONVERSION' and (ends_at is null or ends_at>current_timestamp)
                and effective_from=(select max(effective_from) from reward_rule where kind=r.kind and currency=r.currency
                and effective_from<=current_timestamp)
                """).query(Rate.class).list(),
            db.sql("select * from wallet_credit where user_id=? order by code").param(user).query(Credit.class).list(),
            db.sql("""
                select coalesce(sum(floor((o.total-o.tax_total)*r.points)),0)
                from sales_order o join customer c on c.id=o.customer_id
                join reward_rule r on r.kind='ORDER_COMPLETED' and r.currency=o.currency
                where c.user_id=? and c.verified_at is not null and o.status<>'CANCELLED' and o.stage is not null
                and o.total>o.tax_total and o.total-o.tax_total>=r.minimum
                and r.recorded_at<=o.placed_at and (r.ends_at is null or r.ends_at>o.placed_at)
                and r.effective_from=(select max(x.effective_from) from reward_rule x where x.kind=r.kind
                  and x.currency=r.currency and x.effective_from<=o.placed_at and x.recorded_at<=o.placed_at)
                and not exists(select 1 from reward_entry e where e.order_id=o.id and e.reason='PURCHASE')
                """).param(user).query(Long.class).single());
    }

    public record Report(List<Map<String,Object>> customers,List<Map<String,Object>> ledger,
                         List<Map<String,Object>> coupons,List<Map<String,Object>> funding) {}

    @Transactional(readOnly=true)
    public Report report() {
        return new Report(db.sql("""
                select acquisition_source,registering_company,registering_branch,registering_user,
                count(*) total,count(verified_at) activated,
                sum(case when user_id is null and consent_at is null then 1 else 0 end) guests,
                sum(case when verified_at is null and (consent_at is not null or user_id is not null) then 1 else 0 end) pending
                from customer group by acquisition_source,registering_company,registering_branch,registering_user
                """).query().listOfRows(),
                db.sql("select reason,count(*) entries,sum(points) points from reward_entry group by reason").query().listOfRows(),
                db.sql("""
                    select r.kind,count(*) issued,sum(case when exists(select 1 from reward_redemption d
                       where d.code=c.code and d.released_at is null) then 1 else 0 end) used_count
                    from reward_coupon c join reward_rule r on r.id=c.rule_id group by r.kind
                    """).query().listOfRows(),
                db.sql("""
                    select currency,sum(committed_funding) committed from reward_reconciliation
                    where committed_funding>0 group by currency
                    """).query().listOfRows());
    }

    public record Refund(@NotBlank @Size(max=60) String key,@Positive long lineId,
                         @NotNull @Positive @Digits(integer=15,fraction=4) BigDecimal amount,
                         @NotBlank @Size(max=500) String reason) {}
    public record Returned(long paymentId,long lineId,BigDecimal amount,String reason,Instant createdAt) {}

    public List<Returned> refunds(long order) {
        return db.sql("""
            select payment_id,line_id,amount,reason,created_at from reward_transaction
            where order_id=? and payment_id is not null order by id desc
            """).param(order).query(Returned.class).list();
    }

    // Called after locking the original receipt and order. No external transfer is initiated.
    public void refund(com.webmall.sales.domain.SalesOrder order,com.webmall.sales.domain.Payment payment,
                       long actor,Refund request) {
        var prior=db.sql("""
            select payment_id,line_id,amount,reason,created_at from reward_transaction
            where company_id=? and refund_key=?
            """).params(order.getCompanyId(),request.key).query(Returned.class).optional();
        if(prior.isPresent()) {
            var entry=prior.get();
            check(entry.paymentId==payment.getId() && entry.lineId==request.lineId &&
                entry.amount.compareTo(request.amount)==0 && entry.reason.equals(request.reason.trim()),
                "This refund key was already used for a different refund.");
            return;
        }
        var history=refunds(order.getId());
        // A refund is in the currency's minor unit, as a payment is (audit F-09). An order placed before that rule
        // can carry a four-decimal total, and then its refunds may use the same precision.
        int allowed=com.webmall.shared.domain.MinorUnits.precision(order.getTotal(),order.getCurrency());
        check(request.amount.stripTrailingZeros().scale()<=allowed,
            "Enter the amount returned with at most "+allowed+" decimals for "+order.getCurrency()+".");
        var received=history.stream().filter(x->x.paymentId==payment.getId()).map(Returned::amount)
            .reduce(BigDecimal.ZERO,BigDecimal::add);
        var returned=history.stream().filter(x->x.lineId==request.lineId).map(Returned::amount)
            .reduce(BigDecimal.ZERO,BigDecimal::add);
        // Allocate tax and checkout-level contributions by historical line value, rounding cumulatively.
        // Subtract line-specific platform funding only on the line where it was applied.
        record Weight(long id,BigDecimal basis) {}
        var weights=db.sql("""
            select l.id,l.line_total-coalesce(sum(t.amount),0) basis
            from order_line l left join reward_transaction t on t.line_id=l.id and t.kind='REDEEM' and t.funding='WEBMALL'
            where l.order_id=? group by l.id,l.line_total order by l.id
            """).param(order.getId()).query(Weight.class).list();
        var basis=weights.stream().map(Weight::basis).reduce(BigDecimal.ZERO,BigDecimal::add);
        var before=weights.stream().filter(w->w.id<request.lineId).map(Weight::basis).reduce(BigDecimal.ZERO,BigDecimal::add);
        var weight=weights.stream().filter(w->w.id==request.lineId && w.basis.signum()>0).findFirst()
            .orElseThrow(()->refusal("Select an eligible order line."));
        var eligible=before.add(weight.basis).multiply(order.getTotal()).divide(basis,4,RoundingMode.HALF_UP)
            .subtract(before.multiply(order.getTotal()).divide(basis,4,RoundingMode.HALF_UP));
        if(received.add(request.amount).compareTo(payment.getAmount())>0 ||
           returned.add(request.amount).compareTo(eligible)>0)
            throw refusal("Refund exceeds the remaining receipt or line amount.");
        db.sql("""
            insert into reward_transaction(customer_id,order_id,line_id,company_id,funding,kind,payment_id,
            refund_key,reason,recorded_by,amount,basis,percent_off,currency)
            values(?,?,?,?,'MERCHANT',null,?,?,?,?,?,?,0,?)
            """).params(order.getCustomerId(),order.getId(),request.lineId,order.getCompanyId(),payment.getId(),
                request.key,request.reason.trim(),actor,request.amount,eligible,order.getCurrency()).update();
        var refunded=history.stream().map(Returned::amount).reduce(request.amount,BigDecimal::add);
        restoreTender(order.getId(),request.key,refunded,order.getTotal());
        reverseFunding(order.getId(),order.getCompanyId(),request.key,refunded,order.getTotal());
        if(refunded.compareTo(order.getTotal())==0) reverseBonus(order.getId(),actor,request.key,order.getCompanyId());
        record Award(long userId,long points,String ruleId) {}
        db.sql("select user_id,points,rule_id from reward_entry where order_id=? and reason='PURCHASE'")
            .param(order.getId()).query(Award.class).optional().ifPresent(award->{
                long available=lock(award.userId);
                long target=refunded.multiply(BigDecimal.valueOf(award.points)).divide(order.getTotal(),0,RoundingMode.DOWN).longValueExact();
                // Points already taken back, plus points an earlier refund could not take because they were spent.
                long settled=-db.sql("select coalesce(sum(points),0) from reward_entry where order_id=? and reason='RETURN'")
                    .param(order.getId()).query(Long.class).single()
                    +db.sql("select coalesce(sum(points),0) from reward_shortfall where order_id=?")
                    .param(order.getId()).query(Long.class).single();
                long delta=target-settled;
                if(delta>available) {
                    // The customer already spent these points. The refund is real money the merchant has returned, so it
                    // stands. Take back what is left and flag the rest for platform support (audit F-08).
                    long shortfall=delta-available;
                    log.info("Rewards refund shortfall: {} points",shortfall);
                    db.sql("insert into reward_shortfall(order_id,user_id,refund_key,points) values(?,?,?,?)")
                        .params(order.getId(),award.userId,request.key,shortfall).update();
                    db.sql("insert into platform_audit(actor_id,company_id,action,details) values(?,?,?,?)")
                        .params(actor,order.getCompanyId(),"Points shortfall on refund",
                            "order #"+order.getId()+" · "+shortfall+" points could not be taken back, the customer had spent them · refund "
                                +request.key).update();
                    delta=available;
                }
                if(delta>0) move(award.userId,-delta,"RETURN",order.getId()+"-"+request.key,award.ruleId,order.getId());
            });
    }

    // Cumulative allocation prevents rounding drift across a sequence of partial returns.
    // Every redemption on the order is reduced in proportion, so Webmall stops owing the merchant for returned goods.
    // Only vouchers and checkout points give value back to the customer: wallet_credit reads vouchers alone, and a
    // used promotion code stays used. Whether a converted-points coupon should return to the customer is a policy
    // decision (audit F-08), so this change leaves it untouched.
    private void restoreTender(long order,String key,BigDecimal returned,BigDecimal total) {
        db.sql("""
            update reward_redemption set restored=round(contribution*?/?,4)
            where order_id=? and released_at is null
            """).params(returned,total,order).update();
        record Debit(long userId,long points,String ruleId) {}
        db.sql("select user_id,points,rule_id from reward_entry where order_id=? and reason='CHECKOUT'")
            .param(order).query(Debit.class).optional().ifPresent(debit->{
                lock(debit.userId);
                long target=returned.multiply(BigDecimal.valueOf(-debit.points))
                        .divide(total,0,RoundingMode.DOWN).longValueExact();
                long prior=db.sql("select coalesce(sum(points),0) from reward_entry where order_id=? and reason='RESTORE'")
                        .param(order).query(Long.class).single();
                if(target>prior) move(debit.userId,target-prior,"RESTORE",order+"-"+key,debit.ruleId,order);
            });
    }

    // Webmall-funded percentage campaigns are reversed per original row. The target is cumulative and the delta is
    // written once per refund key, so partial returns add up to the whole share and a repeated key adds nothing.
    private void reverseFunding(long order,long company,String key,BigDecimal returned,BigDecimal total) {
        record Share(long id,BigDecimal amount,BigDecimal reversed) {}
        for(var share:db.sql("""
                select t.id,t.amount,coalesce((select sum(x.amount) from reward_reversal x where x.original_id=t.id),0) reversed
                from reward_transaction t where t.order_id=? and t.kind='REDEEM' and t.funding='WEBMALL'
                and not exists(select 1 from reward_transaction r where r.original_id=t.id) order by t.id
                """).param(order).query(Share.class).list()) {
            var delta=share.amount.multiply(returned).divide(total,4,RoundingMode.HALF_UP).min(share.amount)
                    .subtract(share.reversed);
            if(delta.signum()>0) db.sql("insert into reward_reversal(original_id,order_id,company_id,refund_key,amount) values(?,?,?,?,?)")
                    .params(share.id,order,company,key,delta).update();
        }
    }

    public void release(long order) {
        record Debit(long userId,long points,String ruleId) {}
        db.sql("""
            select user_id,points,rule_id from reward_entry where order_id=? and reason='CHECKOUT'
            and not exists(select 1 from reward_entry where order_id=? and reason='RESTORE')
            """).params(order,order).query(Debit.class).optional().ifPresent(debit->{
                lock(debit.userId);
                move(debit.userId,-debit.points,"RESTORE",Long.toString(order),debit.ruleId,order);
            });
        db.sql("""
            insert into reward_transaction(reward_id,customer_id,order_id,line_id,company_id,funding,kind,
                original_id,amount,basis,percent_off,currency)
            select reward_id,customer_id,order_id,line_id,company_id,funding,'REVERSAL',id,amount,basis,percent_off,currency
            from reward_transaction t where t.order_id=? and kind='REDEEM'
            and not exists(select 1 from reward_transaction x where x.original_id=t.id)
            """).param(order).update();
        db.sql("update reward_redemption set released_at=current_timestamp where order_id=? and released_at is null")
                .param(order).update();
    }

    public boolean hasCoupon(Collection<String> codes) {
        var candidates=codes.stream().filter(code->!code.startsWith("@POINTS-")).toList();
        return !candidates.isEmpty() && db.sql("""
            select count(*) from reward_coupon where code in (:codes) and credit_type is null
            """).param("codes",candidates).query(Long.class).single()>0;
    }

    // Lock in canonical order. Apply fixed coupons first, then percentages on the remaining amount.
    public Map<String,BigDecimal> price(long user,List<String> codes,String currency,BigDecimal gross, String channel) {
        return price(user,codes,currency,gross,channel,false);
    }

    public Map<String,BigDecimal> price(long user,List<String> codes,String currency,BigDecimal gross,
                                         String channel,boolean automatic) {
        var sorted=new TreeSet<>(codes);
        check(sorted.size()==codes.size(),"Each code can be used once per order.");
        var rules=new LinkedHashMap<String,Rule>();
        var credits=new LinkedHashMap<String,BigDecimal>();
        var points=sorted.stream().filter(k->k.startsWith("@POINTS-")).toList();
        check(points.size()<=1,"Use one points redemption per order.");
        sorted.removeAll(points);
        for(String code:sorted) {
            var id=db.sql("""
                select rule_id from reward_coupon where code=? and source not like 'checkout:%' and (user_id is null or user_id=?) for update
                """).params(code,user).query(String.class).optional()
                    .orElseThrow(()->refusal("Coupon unavailable."));
            if(id.equals("platform-adjustment")) {
                var credit=db.sql("select * from wallet_credit where code=? and user_id=?")
                    .params(code,user).query(Credit.class).optional()
                    .orElseThrow(()->refusal("Credit unavailable."));
                check(channel.equals("ONLINE"),"This voucher can only be used online.");
                check(currency.equals(credit.currency),"This voucher uses a different currency.");
                check(!"REVOKED".equals(credit.status),"This voucher has been revoked.");
                check(!"EXPIRED".equals(credit.status),"This voucher has expired.");
                check(credit.balance.signum()>0,"This voucher has no remaining balance.");
                credits.put(code,credit.balance);
                continue;
            }
            var r=db.sql("select * from reward_rule where id=?").param(id).query(Rule.class).single();
            var now=Instant.now();
            check(r.channel.equals("BOTH") || r.channel.equals(channel),"This coupon is not valid for this sales channel.");
            check(r.currency.equals(currency),"This coupon uses a different currency.");
            check(!r.effectiveFrom.isAfter(now),"This coupon is not active yet.");
            check(r.endsAt==null || now.isBefore(r.endsAt),"This coupon has expired.");
            check(gross.compareTo(r.minimum)>=0,"Spend at least "+r.minimum.stripTrailingZeros().toPlainString()+" to use this coupon.");
            check(db.sql("""
                select count(distinct coalesce(o.group_reference,cast(o.id as varchar))) from reward_redemption d join sales_order o on o.id=d.order_id
                where d.code=? and d.released_at is null
                """).param(code).query(Long.class).single()<r.maxUses,"This coupon has reached its usage limit.");
            long each=db.sql("select coalesce(per_customer_limit,0) from reward_rule where id=?").param(r.id).query(Long.class).single();
            check(each==0 || user<=0 || db.sql("""
                select count(distinct coalesce(o.group_reference,cast(o.id as varchar))) from reward_redemption d
                join reward_coupon k on k.code=d.code join sales_order o on o.id=d.order_id
                join customer c on c.id=o.customer_id
                where k.rule_id=? and c.user_id=? and d.released_at is null
                """).params(r.id,user).query(Long.class).single()<each,"You have already used this coupon the maximum number of times.");
            rules.put(code,r);
        }
        var result=new LinkedHashMap<String,BigDecimal>();
        if(automatic || rules.size()>1) check(rules.values().stream().allMatch(Rule::compatible),"These offers cannot be combined.");
        var left=gross;
        for(boolean percent:new boolean[]{false,true}) {
            for(var entry:rules.entrySet()) {
                var r=entry.getValue();
                if(r.percentOff!=percent) continue;
                var discount=percent?com.webmall.shared.domain.MinorUnits.round(left.multiply(r.amount).movePointLeft(2),currency):r.amount;
                if(r.cap!=null) discount=discount.min(r.cap);
                discount=discount.min(left);
                check(discount.signum()>0,"This coupon would not reduce the price.");
                result.put(entry.getKey(),discount);
                left=left.subtract(discount);
            }
        }
        if(!points.isEmpty()) {
            check(user>0,"Sign in to spend points.");
            check(channel.equals("ONLINE"),"Points can only be spent online.");
            var token=points.get(0);
            var rate=conversion(currency,token);
            long count=Long.parseLong(token.substring(8));
            check(lock(user)>=count,"You do not have that many points.");
            check(gross.compareTo(rate.minimum)>=0,"Spend at least "+rate.minimum.stripTrailingZeros().toPlainString()+" to spend points.");
            var value=rate.amount.multiply(BigDecimal.valueOf(count/rate.points));
            if(value.compareTo(left)>0) throw refusal("Select fewer points for this checkout.");
            result.put(token,value);
            left=left.subtract(value);
        }
        for(var credit:credits.entrySet()) {
            check(left.signum()>0,"The order is already covered, so this voucher is not needed.");
            var amount=left.min(credit.getValue());
            result.put(credit.getKey(),amount);
            left=left.subtract(amount);
        }
        return result;
    }

    private Rule conversion(String currency,String token) {
        check(token.matches("@POINTS-[1-9][0-9]{0,11}"),"That points amount is not valid.");
        var rate=active("POINTS_CONVERSION",currency,Instant.now())
                .orElseThrow(()->refusal("Conversion unavailable."));
        check(rate.points>0 && Long.parseLong(token.substring(8))%rate.points==0,
                "Points must be spent in a multiple of "+rate.points+".");
        return rate;
    }

    public void settlePoints(long user,String currency,String token,BigDecimal total,BigDecimal before,
                             BigDecimal amount,long order) {
        var rate=conversion(currency,token);
        long count=Long.parseLong(token.substring(8));
        check(rate.amount.multiply(BigDecimal.valueOf(count/rate.points)).compareTo(total)==0,
                "The points no longer match the order total. Review the order and try again.");
        // Cumulative rounding conserves integer points across merchant orders.
        var scale=BigDecimal.valueOf(count);
        long units=before.add(amount).multiply(scale).divide(total,0,RoundingMode.HALF_UP).longValueExact()
                -before.multiply(scale).divide(total,0,RoundingMode.HALF_UP).longValueExact();
        check(lock(user)>=units,"You no longer have enough points for this order.");
        move(user,-units,"CHECKOUT",Long.toString(order),rate.id,order);
        String code="PTS-"+UUID.randomUUID();
        db.sql("insert into reward_coupon(code,rule_id,user_id,source) values(?,?,?,?)")
                .params(code,rate.id,user,"checkout:"+order).update();
        redeem(code,order,amount);
    }

    public void redeem(String code,long order,BigDecimal amount) {
        db.sql("insert into reward_redemption(code,order_id,contribution) values(?,?,?)").params(code,order,amount).update();
    }
}
