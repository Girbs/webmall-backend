package com.webmall.rewards;

import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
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

    private static void check(boolean ok) {
        if (!ok) throw new BusinessRuleException("Check promotion eligibility, dates, limits and currency.");
    }

    public record Adjustment(@NotNull UUID key,@NotBlank @Email @Size(max=254) String email,
                             @Min(-10000000) @Max(10000000) long points,@NotBlank @Size(max=500) String reason) {}
    public record CustomerBalance(long customerId,long balance,long earned,long redeemed) {}

    public CustomerBalance adjust(long actor,Adjustment a) {
        check(a.points!=0);
        record Account(long id,long userId) {}
        var account=db.sql("""
            select c.id,c.user_id from customer c join app_user u on c.user_id=u.id
            where lower(u.email)=lower(?) and c.verified_at is not null and u.status='ACTIVE'
            """).param(a.email.trim()).query(Account.class).optional()
            .orElseThrow(()->new BusinessRuleException("Select an active verified customer."));
        long user=account.userId;
        long before=lock(user);
        String reference=a.key.toString();
        var prior=db.sql("""
            select id from reward_entry where user_id=? and reference=? and reason='ADJUSTMENT'
            """).params(user,reference).query(Long.class).optional();
        if(prior.isPresent()) {
            check(db.sql("select count(*) from reward_entry where id=? and issued_by=? and points=? and justification=?")
                    .params(prior.get(),actor,a.points,a.reason.trim()).query(Long.class).single()==1);
        } else {
            if(before+a.points<0) throw new BusinessRuleException("Insufficient available points.");
            move(user,a.points,"ADJUSTMENT",reference,"platform-adjustment",null);
            db.sql("update reward_entry set issued_by=?,justification=? where user_id=? and reference=? and reason='ADJUSTMENT'")
                .params(actor,a.reason.trim(),user,reference).update();
        }
        return db.sql("""
            select c.id customer_id,u.reward_points_balance balance,
            coalesce(sum(case when e.points>0 then e.points else 0 end),0) earned,
            coalesce(sum(case when e.reason='COUPON_CONVERSION' then -e.points else 0 end),0) redeemed
            from customer c join app_user u on u.id=c.user_id left join reward_entry e on e.user_id=c.user_id
            where c.id=? group by c.id,u.reward_points_balance
            """).param(account.id).query(CustomerBalance.class).single();
    }

    public record Setting(@NotNull UUID key,@NotBlank @Size(max=120) String title,
            @NotNull @Pattern(regexp="PROMOTION|POINTS_CONVERSION|ORDER_COMPLETED|REFERRAL_REWARD|WELCOME") String kind,
            @NotNull @Pattern(regexp="[A-Z]{3}") String currency,
            @PositiveOrZero @Max(1000000) long points,
            @NotNull @Digits(integer=10,fraction=4) @PositiveOrZero BigDecimal amount,
            @NotNull @Digits(integer=10,fraction=4) @PositiveOrZero BigDecimal minimum,
            @Pattern(regexp="[A-Z0-9_-]{3,48}") String code, boolean percentOff,boolean compatible,
            @Positive int maxUses,@NotNull Instant start,Instant end) {}

    public void configure(long actor,Setting s) {
        boolean promo=s.kind.equals("PROMOTION");
        boolean earn=s.kind.equals("ORDER_COMPLETED");
        check(promo==(s.code!=null) && (promo || s.maxUses==1));
        check(!s.percentOff || promo);
        check(promo || s.kind.equals("WELCOME") ? s.points==0 : s.points>0);
        check(!earn || s.amount.signum()==0);
        publish(new Rule(s.key.toString(),s.kind,s.currency,s.start,s.end,s.points,s.amount,s.minimum,null,
            s.percentOff,s.compatible,s.maxUses,s.title,s.code,Long.toString(actor),"ONLINE"));
    }

    public List<Rule> settings() {
        return db.sql("select * from reward_rule where kind<>'ADJUSTMENT' order by recorded_at desc limit 200").query(Rule.class).list();
    }

    // Caller holds the order lock. Earn only on completed, fully paid, net merchandise.
    public void completed(com.webmall.sales.domain.SalesOrder order,BigDecimal received) {
        if(order.getCustomerId()==null || !"COMPLETED".equals(order.getStage()) ||
                order.getTotal().signum()<=0 || received.compareTo(order.getTotal())<0) return;
        var rule=active("ORDER_COMPLETED",order.getCurrency(),Instant.now());
        if(rule.isEmpty() || rule.get().effectiveFrom.isAfter(order.getPlacedAt())) return;
        var account=db.sql("select user_id from customer where id=? and verified_at is not null and user_id is not null")
                .param(order.getCustomerId()).query(Long.class).optional();
        if(account.isEmpty()) return;
        long user=account.get();
        db.sql("select id from app_user where id=? for update").param(user).query(Long.class).single();
        if(db.sql("select count(*) from reward_entry where order_id=? and reason='PURCHASE'")
            .param(order.getId()).query(Long.class).single()>0) return;
        var basis=order.getTotal().subtract(order.getTaxTotal());
        if(basis.signum()<=0 || basis.compareTo(rule.get().minimum)<0) return;
        long points=basis.multiply(BigDecimal.valueOf(rule.get().points)).setScale(0,RoundingMode.DOWN).longValueExact();
        if(points==0) return;
        move(user,points,"PURCHASE",order.getId().toString(),rule.get().id,order.getId());
        db.sql("update reward_entry set earning_basis=? where order_id=? and reason='PURCHASE'")
            .params(basis,order.getId()).update();
    }

    public void publish(Rule r) {
        boolean promo=r.kind.equals("PROMOTION");
        check(promo==(r.code!=null) && (!r.percentOff || r.amount.compareTo(BigDecimal.valueOf(100))<=0));
        check(r.endsAt==null || r.endsAt.isAfter(r.effectiveFrom));
        check(!r.kind.equals("POINTS_CONVERSION") || (!r.percentOff && r.points>0));
        check((r.kind.equals("REFERRAL_REWARD") || r.kind.equals("ORDER_COMPLETED")) ? r.points>0 : r.amount.signum()>0);
        check(promo || (r.maxUses==1 && r.channel.equals("ONLINE")));
        var previous=db.sql("select * from reward_rule where id=?").param(r.id).query(Rule.class).optional();
        if(previous.isPresent()) {
            var old=previous.get();
            check(old.kind.equals(r.kind) && old.currency.equals(r.currency) && old.effectiveFrom.equals(r.effectiveFrom)
                    && Objects.equals(old.endsAt,r.endsAt) && old.points==r.points && old.amount.compareTo(r.amount)==0
                    && old.minimum.compareTo(r.minimum)==0 && Objects.compare(old.cap,r.cap,Comparator.nullsFirst(BigDecimal::compareTo))==0
                    && old.percentOff==r.percentOff && old.compatible==r.compatible && old.maxUses==r.maxUses
                    && old.channel.equals(r.channel) && old.title.equals(r.title) && Objects.equals(old.code,r.code) && old.approvedBy.equals(r.approvedBy));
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
        qualify(customer);
    }

    private void move(long user,long points,String reason,String reference,String rule,Long order) {
        check(db.sql("update app_user set reward_points_balance=reward_points_balance+? where id=? and reward_points_balance+?>=0")
                .params(points,user,points).update()==1);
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

    public void reverse(long order) {
        record Earned(long userId,long points,String ruleId) {}
        db.sql("""
            select user_id,points,rule_id from reward_entry where order_id=? and reason='PURCHASE'
            and not exists(select 1 from reward_entry where order_id=? and reason='PURCHASE_VOID')
            """).params(order,order).query(Earned.class).optional().ifPresent(e -> {
                if(lock(e.userId)<e.points) throw new BusinessRuleException("Earned points have been spent. Review this payment with the platform.");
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
        var rule=active("POINTS_CONVERSION",currency,Instant.now()).orElseThrow(()->new BusinessRuleException("Conversion unavailable."));
        if(balance<rule.points) throw new BusinessRuleException("Insufficient reward points.");
        move(user,-rule.points,"COUPON_CONVERSION",ref,rule.id,null);
        issue(user,rule.id,ref);
    }

    public record Rate(String id,String currency,long points,BigDecimal amount) {}
    public record Wallet(String referralCode,String link,long balance,List<Map<String,Object>> history,
                         List<Map<String,Object>> coupons,List<Rate> rates) {}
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
                where (c.user_id=? or c.user_id is null) and r.effective_from<=current_timestamp order by c.issued_at desc limit 100
                """).param(user).query().listOfRows(),
            db.sql("""
                select r.id,r.currency,r.points,r.amount from reward_rule r where kind='POINTS_CONVERSION' and (ends_at is null or ends_at>current_timestamp)
                and effective_from=(select max(effective_from) from reward_rule where kind=r.kind and currency=r.currency
                and effective_from<=current_timestamp)
                """).query(Rate.class).list());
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
                    select currency,sum(platform_funding) committed from reward_settlement
                    where platform_funding>0 group by currency
                    """).query().listOfRows());
    }

    public void release(long order) {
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

    // Lock in canonical order. Apply fixed coupons first, then percentages on the remaining amount.
    public Map<String,BigDecimal> price(long user,List<String> codes,String currency,BigDecimal gross, String channel) {
        return price(user,codes,currency,gross,channel,false);
    }

    public Map<String,BigDecimal> price(long user,List<String> codes,String currency,BigDecimal gross,
                                         String channel,boolean automatic) {
        var sorted=new TreeSet<>(codes);
        check(sorted.size()==codes.size());
        var rules=new LinkedHashMap<String,Rule>();
        for(String code:sorted) {
            var id=db.sql("""
                select rule_id from reward_coupon where code=? and (user_id is null or user_id=?) for update
                """).params(code,user).query(String.class).optional()
                    .orElseThrow(()->new BusinessRuleException("Coupon unavailable."));
            var r=db.sql("select * from reward_rule where id=?").param(id).query(Rule.class).single();
            var now=Instant.now();
            check(r.channel.equals("BOTH") || r.channel.equals(channel));
            check(r.currency.equals(currency) && !r.effectiveFrom.isAfter(now) && (r.endsAt==null || now.isBefore(r.endsAt))
                    && gross.compareTo(r.minimum)>=0 && ((!automatic && sorted.size()==1) || r.compatible));
            check(db.sql("""
                select count(distinct coalesce(o.group_reference,cast(o.id as varchar))) from reward_redemption d join sales_order o on o.id=d.order_id
                where d.code=? and d.released_at is null
                """).param(code).query(Long.class).single()<r.maxUses);
            rules.put(code,r);
        }
        var result=new LinkedHashMap<String,BigDecimal>();
        var left=gross;
        for(boolean percent:new boolean[]{false,true}) {
            for(var entry:rules.entrySet()) {
                var r=entry.getValue();
                if(r.percentOff!=percent) continue;
                var discount=percent?left.multiply(r.amount).movePointLeft(2).setScale(4,RoundingMode.HALF_UP):r.amount;
                if(r.cap!=null) discount=discount.min(r.cap);
                discount=discount.min(left);
                check(discount.signum()>0);
                result.put(entry.getKey(),discount);
                left=left.subtract(discount);
            }
        }
        return result;
    }

    public void redeem(String code,long order,BigDecimal amount) {
        db.sql("insert into reward_redemption(code,order_id,contribution) values(?,?,?)").params(code,order,amount).update();
    }
}
