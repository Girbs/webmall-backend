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

    public void publish(Rule r) {
        boolean promo=r.kind.equals("PROMOTION");
        check(promo==(r.code!=null) && (!r.percentOff || r.amount.compareTo(BigDecimal.valueOf(100))<=0));
        check(r.endsAt==null || r.endsAt.isAfter(r.effectiveFrom));
        check(!r.kind.equals("POINTS_CONVERSION") || (!r.percentOff && r.points>0));
        check(r.kind.equals("REFERRAL_REWARD") ? r.points>0 : r.amount.signum()>0);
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
                    select currency,sum(platform_contribution) committed from webmall_order_funding
                    where status<>'CANCELLED' and platform_contribution>0 group by currency
                    """).query().listOfRows());
    }

    public void release(long order) {
        db.sql("update reward_redemption set released_at=current_timestamp where order_id=? and released_at is null")
                .param(order).update();
    }

    // Lock in canonical order. Apply fixed coupons first, then percentages on the remaining amount.
    public Map<String,BigDecimal> price(long user,List<String> codes,String currency,BigDecimal gross, String channel) {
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
                    && gross.compareTo(r.minimum)>=0 && (sorted.size()==1 || r.compatible));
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
