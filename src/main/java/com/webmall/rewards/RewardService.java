package com.webmall.rewards;

import com.webmall.company.api.CompanyView;
import com.webmall.company.api.SaleAmounts;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
@Transactional
public class RewardService {
    private final JdbcClient db;
    // How long after completion an order stays open to returns before Webmall's funding on it counts as ready to
    // settle (audit F-04). A business decision: the default is 14 days and is set per environment.
    private final Duration settlementWindow;

    public RewardService(JdbcClient db,@Value("${webmall.rewards.settlement-window:14d}") Duration settlementWindow) {
        if(settlementWindow.isNegative()) throw new IllegalArgumentException("The settlement window cannot be negative");
        this.db=db;
        this.settlementWindow=settlementWindow;
    }
    public record Create(@NotBlank @Size(max=120) String name, Long companyId, Long productId, Long stockId,
                         @NotNull @Pattern(regexp="[A-Z]{3}") String currency,
                         @NotNull @DecimalMin("0.0001") @DecimalMax("99.9999") @Digits(integer=2,fraction=4) BigDecimal percentOff,
                         @NotNull Instant startsAt, Instant endsAt, boolean combinable, @Min(0) @Max(999) int priority,
                         @Pattern(regexp="PHYSICAL|SERVICE|EVENT") String offering,Long eventId) {
        public Create { if(offering==null) offering="PHYSICAL"; }
    }
    public record Reward(long id,String name,String ownerType,Long companyId,Long productId,Long stockId,
                         String scope,String currency,BigDecimal percentOff,Instant startsAt,Instant endsAt,
                         boolean combinable,int priority,boolean enabled,String offering,Long eventId) {}
    public record Target(long productId,String name,Long stockId,String reference,BigDecimal price,BigDecimal cost,BigDecimal available) {}
    public record Entry(long id,String name,String kind,String funding,String reference,String currency,BigDecimal amount,Instant createdAt) {}
    public record Settlement(String currency,BigDecimal payable,BigDecimal merchantDiscount,BigDecimal platformFunding,
                             BigDecimal voucherCredit,BigDecimal pointsCredit,BigDecimal restoredCredit,BigDecimal refunded,
                             BigDecimal netEntitlement,BigDecimal committedFunding,
                             BigDecimal eligibleFunding,BigDecimal pendingFunding) {}
    public record Report(List<Reward> rewards,List<Entry> transactions,List<Settlement> settlements) {}
    private static void check(boolean valid,String message) {
        if (!valid) throw new BusinessRuleException(message);
    }

    public List<Target> targets(long company) {
        return db.sql("""
            select p.id product_id,p.name,l.id stock_id,r.reference,coalesce(v.price,p.sale_price) price,l.unit_cost cost,
                   l.quantity_received-coalesce((select sum(o.quantity) from lot_outflow o where o.stock_id=l.id),0) available
            from product p join product_variant v on v.product_id=p.id and v.active
            join reception_line l on l.variant_id=v.id and l.company_id=p.company_id
            join reception r on r.id=l.reception_id and r.status='POSTED'
            join branch b on b.id=l.branch_id and b.status='ACTIVE'
            where p.company_id=? and p.online and p.status='ACTIVE' and p.product_type='PHYSICAL'
            and not exists(select 1 from stock_count sc where sc.branch_id=b.id and sc.status='OPEN')
            order by p.name,l.id
            """).param(company).query(Target.class).list().stream()
            .filter(t->t.available.signum()>0 && t.price.signum()>0).toList();
    }

    public record Offering(long id,String name,String type) {}
    public List<Offering> offerings(long company) {
        return db.sql("""
            select id,name,'SERVICE' as type from product where company_id=? and product_type='SERVICE'
            and status='ACTIVE' and online and not internal_service and not varied and not booking_required and pricing_model='FIXED'
            union all
            select id,name,'EVENT' as type from business_event where company_id=? and published
            and private_key is null and ends>current_timestamp order by name
            """).params(company,company).query(Offering.class).list();
    }

    public void create(Long tenant,long actor,Create c) {
        check(tenant==null || c.companyId==null,"The merchant is determined by your session.");
        Long company=tenant==null ? c.companyId : tenant;
        check(c.endsAt==null || c.endsAt.isAfter(c.startsAt),"End must follow start.");
        check(c.stockId==null || c.productId!=null,"Select a product for this lot.");
        check(c.productId==null || company!=null,"Select the merchant first.");
        check(c.stockId==null || c.offering.equals("PHYSICAL"),"Only physical products have lots.");
        check(c.eventId==null || (company!=null && c.offering.equals("EVENT")),"Select the event merchant.");
        check(!c.offering.equals("EVENT") || c.productId==null,"Events cannot target products.");
        if(company!=null) {
            check(db.sql("select count(*) from company where id=? and currency=? and status='ACTIVE'")
                .params(company,c.currency).query(Long.class).single()==1,"Check company and currency.");
            Long target=c.eventId==null?c.productId:c.eventId;
            if(!c.offering.equals("PHYSICAL") && target!=null)
                check(offerings(company).stream().anyMatch(o->o.type.equals(c.offering) && o.id==target),"Offering unavailable.");
            else if(c.productId!=null) check(targets(company).stream().anyMatch(t->c.productId==t.productId &&
                (c.stockId==null || c.stockId.equals(t.stockId))),"Select available stock for this company and product.");
        }
        String scope=company==null?"MARKETPLACE":c.productId==null?"COMPANY":c.stockId==null?"PRODUCT":"STOCK";
        db.sql("""
            insert into reward(name,owner_type,company_id,product_id,stock_id,scope,currency,percent_off,
            starts_at,ends_at,combinable,priority,created_by,offering,event_id) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """).params(c.name.trim(),tenant==null?"WEBMALL":"MERCHANT",company,c.productId,c.stockId,scope,
                c.currency,c.percentOff,java.sql.Timestamp.from(c.startsAt),c.endsAt==null?null:java.sql.Timestamp.from(c.endsAt),c.combinable,c.priority,actor,c.offering,c.eventId).update();
        // A merchant's own change is recorded against its company; a platform campaign has none (audit F-12).
        audit(actor,tenant,"Promotion created",c.name.trim()+" · "+c.percentOff.stripTrailingZeros().toPlainString()+"% · "+c.currency
            +(company==null?" · all merchants":" · merchant #"+company));
    }

    // The company is null for a platform-wide promotion, which has no single merchant.
    private void audit(long actor,Long company,String action,String details) {
        db.sql("insert into platform_audit(actor_id,company_id,action,details) values(?,?,?,?)")
            .params(actor,company,action,details.length()>500?details.substring(0,500):details).update();
    }

    public Report report(Long tenant) {
        String filter=tenant==null?"":" where r.owner_type='MERCHANT' and r.company_id="+tenant;
        var rules=db.sql("select r.* from reward r"+filter+" order by r.id desc").query(Reward.class).list();
        var entries=db.sql("""
            select t.id,r.name,t.kind,t.funding,o.reference,t.currency,t.amount,t.created_at
            from reward_transaction t join reward r on r.id=t.reward_id join sales_order o on o.id=t.order_id
            """+(tenant==null?"":" where t.company_id="+tenant)+" order by t.id desc limit 200").query(Entry.class).list();
        // Funding is ready to settle only on an order that is completed, paid in full and past the return window
        // (audit F-04). Everything else Webmall has committed is pending. The two parts add up to committed_funding.
        String summary="""
            select r.currency,sum(r.payable) payable,sum(r.merchant_discount) merchant_discount,
            sum(r.platform_funding) platform_funding,sum(r.voucher_credit) voucher_credit,sum(r.points_credit) points_credit,
            sum(r.restored_credit) restored_credit,sum(r.refunded) refunded,sum(r.net_entitlement) net_entitlement,
            sum(r.committed_funding) committed_funding,
            sum(case when e.order_id is null then 0 else r.committed_funding end) eligible_funding,
            sum(case when e.order_id is null then r.committed_funding else 0 end) pending_funding
            from reward_reconciliation r left join (
                select o.id order_id from sales_order o where o.stage='COMPLETED'
                and (select coalesce(sum(p.amount),0) from payment p where p.order_id=o.id and p.status='RECEIVED')>=o.total
                and (select max(a.occurred_at) from order_activity a where a.order_id=o.id and a.event_type='COMPLETED')<=:cutoff
            ) e on e.order_id=r.order_id
            """;
        var totals=db.sql(summary+(tenant==null?"":" where r.company_id=:company")+" group by r.currency order by r.currency")
            .param("cutoff",java.sql.Timestamp.from(Instant.now().minus(settlementWindow)));
        if(tenant!=null) totals=totals.param("company",tenant);
        return new Report(rules,entries,totals.query(Settlement.class).list());
    }

    public void enable(Long tenant,long actor,long id,boolean enabled) {
        int count=tenant==null ? db.sql("update reward set enabled=?,updated_by=?,updated_at=current_timestamp where id=? and owner_type='WEBMALL'")
            .params(enabled,actor,id).update() : db.sql("update reward set enabled=?,updated_by=?,updated_at=current_timestamp where id=? and company_id=? and owner_type='MERCHANT'")
            .params(enabled,actor,id,tenant).update();
        check(count==1,"Reward unavailable.");
        audit(actor,tenant,enabled?"Promotion activated":"Promotion deactivated","Promotion #"+id);
    }

    public record Allocation(Reward reward,OrderLine line,BigDecimal basis,BigDecimal amount) {}

    private static final String LIVE = """
        select r.* from reward r where r.enabled and r.starts_at<=current_timestamp
        and (r.ends_at is null or r.ends_at>current_timestamp)
        """;
    private static final String PRIORITY = " order by r.owner_type,r.priority desc,r.id";

    private record Saving(Reward reward,BigDecimal basis,BigDecimal amount) {}
    private List<Saving> savings(List<Reward> rules,long company,String currency,long product,Long stock,BigDecimal left) {
        var applied=new ArrayList<Saving>();
        for(var r:rules) {
            if(!r.currency.equals(currency) || (r.companyId!=null && r.companyId!=company)) continue;
            if(r.productId!=null && r.productId!=product) continue;
            if(r.stockId!=null && !r.stockId.equals(stock)) continue;
            if(!applied.isEmpty() && !r.combinable) continue;
            var amount=com.webmall.shared.domain.MinorUnits.round(left.multiply(r.percentOff).movePointLeft(2),currency);
            if(amount.signum()==0 || amount.compareTo(left)>=0) continue;
            applied.add(new Saving(r,left,amount));
            left=left.subtract(amount);
            if(!r.combinable) break;
        }
        return applied;
    }

    public record Offer(BigDecimal price,BigDecimal saving,boolean limited,Instant endsAt) {}

    // Batch projection for the first purchasable unit. Checkout always re-allocates under stock locks.
    @Transactional(readOnly=true)
    public Map<Long,Offer> offers(Collection<Long> products) {
        if(products.isEmpty()) return Map.of();
        var rules=db.sql(LIVE+"""
            and r.offering='PHYSICAL' and (r.company_id is null or r.company_id in (select company_id from product where id in (:products)))
            and (r.product_id is null or r.product_id in (:products))
            """+PRIORITY).param("products",products).query(Reward.class).list();
        if(rules.isEmpty()) return Map.of();
        record FirstLot(long companyId,long productId,long variantId,long stockId,String currency,BigDecimal price,BigDecimal available) {}
        var lots=db.sql("""
            select company_id,product_id,variant_id,stock_id,currency,price,available from (
                select l.company_id,p.id product_id,v.id variant_id,l.id stock_id,c.currency,
                  coalesce(v.price,p.sale_price) price,l.quantity_received-coalesce(m.spent,0) available,
                  row_number() over(partition by v.id order by b.is_default desc,b.id,r.received_at,l.id) seq
                from product p join company c on c.id=p.company_id
                join product_variant v on v.product_id=p.id and v.active
                join reception_line l on l.variant_id=v.id and l.company_id=c.id
                join reception r on r.id=l.reception_id and r.status='POSTED'
                join branch b on b.id=l.branch_id and b.status='ACTIVE'
                left join (select stock_id,sum(quantity) spent from lot_outflow group by stock_id) m on m.stock_id=l.id
                where p.id in (:products) and l.quantity_received>coalesce(m.spent,0)
                and not exists(select 1 from stock_count sc where sc.branch_id=b.id and sc.status='OPEN')
            ) candidates where seq=1 and available>=1 and price>0
            """).param("products",products).query(FirstLot.class).list();
        var offers=new HashMap<Long,Offer>();
        for(var lot:lots) {
            var applied=savings(rules,lot.companyId,lot.currency,lot.productId,lot.stockId,lot.price);
            if(applied.isEmpty()) continue;
            var saving=applied.stream().map(Saving::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            boolean limited=applied.stream().anyMatch(a->a.reward.stockId!=null);
            var end=applied.stream().map(a->a.reward.endsAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
            offers.put(lot.variantId,new Offer(lot.price.subtract(saving),saving,limited,end));
        }
        return offers;
    }

    /** A fixed-price service, or one ticket tier of an event, that may carry an automatic promotion. */
    public record Listed(long key,long companyId,String currency,BigDecimal price,Long productId,Long eventId) {}

    // Read-only projection for services and event tickets. It uses the same rules and rounding as apply(),
    // so the displayed price is the price the order will be given. These offerings have no stock lots.
    @Transactional(readOnly=true)
    public Map<Long,Offer> offers(String offering,Collection<Listed> items) {
        if(items.isEmpty()) return Map.of();
        var rules=db.sql(LIVE+" and r.offering=?"+PRIORITY).param(offering).query(Reward.class).list();
        if(rules.isEmpty()) return Map.of();
        var offers=new HashMap<Long,Offer>();
        for(var item:items) {
            if(item.price.signum()<=0) continue;
            var matching=rules.stream().filter(r->r.eventId==null || r.eventId.equals(item.eventId)).toList();
            var applied=savings(matching,item.companyId,item.currency,item.productId==null?-1L:item.productId,null,item.price);
            if(applied.isEmpty()) continue;
            var saving=applied.stream().map(Saving::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var end=applied.stream().map(a->a.reward.endsAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
            offers.put(item.key,new Offer(item.price.subtract(saving),saving,false,end));
        }
        return offers;
    }

    public void apply(SalesOrder order,CompanyView company) {
        apply(order,company,"PHYSICAL",null);
    }

    public void apply(SalesOrder order,CompanyView company,String offering,Long event) {
        var rules=db.sql(LIVE+" and r.offering=? and r.currency=? and (r.company_id is null or r.company_id=?)"+PRIORITY)
                .params(offering,company.currency(),company.id()).query(Reward.class).list().stream()
                .filter(rule->rule.eventId==null || rule.eventId.equals(event)).toList();
        if(rules.isEmpty()) return;
        BigDecimal merchant=BigDecimal.ZERO,platform=BigDecimal.ZERO;
        for(var line:order.getLines()) {
            for(var a:savings(rules,company.id(),company.currency(),line.getCatalogProductId(),line.getStockId(),line.getLineTotal())) {
                order.getRewardAllocations().add(new Allocation(a.reward,line,a.basis,a.amount));
                if(a.reward.ownerType.equals("MERCHANT")) {
                    merchant=merchant.add(a.amount);
                    line.setLineTotal(line.getLineTotal().subtract(a.amount));
                } else platform=platform.add(a.amount);
            }
        }
        order.setSubtotal(order.getSubtotal().subtract(merchant));
        var amounts=SaleAmounts.ofOrder(order.getSubtotal(),company);
        order.setTaxTotal(amounts.tax());
        order.setTotal(amounts.total().subtract(platform));
    }

    public void record(SalesOrder order) {
        for(var a:order.getRewardAllocations()) db.sql("""
            insert into reward_transaction(reward_id,customer_id,order_id,line_id,company_id,funding,kind,
            amount,basis,percent_off,currency) values(?,?,?,?,?,?,'REDEEM',?,?,?,?)
            """).params(a.reward.id,order.getCustomerId(),order.getId(),a.line.getId(),order.getCompanyId(),
                a.reward.ownerType,a.amount,a.basis,a.reward.percentOff,order.getCurrency()).update();
    }
}
