package com.webmall.sales.service;

import com.webmall.company.domain.Company;
import com.webmall.company.api.CompanyLookup;
import com.webmall.catalog.repository.MarketplaceStock;
import com.webmall.catalog.service.ProductImages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.beans.factory.annotation.Value;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static com.webmall.shared.security.Permission.*;

@Service
public class DashboardService {
    private final EntityManager em;
    private final SalesOrderRepository orders;

    private final JdbcClient db;
    private final ProductImages images;
    private final String origin;

    public DashboardService(EntityManager em, SalesOrderRepository orders, JdbcClient db, ProductImages images,
                            @Value("${WEBMALL_MARKETPLACE_ORIGIN:}") String origin) {
        this.db = db;
        this.images = images;
        this.origin = origin.replaceFirst("/+$", "");
        this.em = em;
        this.orders = orders;
    }

    public record Sales(String currency, List<BigDecimal> daily, BigDecimal previous, long count,
                        List<BigDecimal> net, List<BigDecimal> profit, BigDecimal previousNet, BigDecimal previousProfit,
                        Map<String, BigDecimal> channels) {}
    public record Pipeline(Map<OrderStatus, Long> statuses, List<Long> volume, Long unpaid, Long unpaidReserved) {}
    public record Dashboard(ZoneId zone, LocalDate start, Instant from, Instant end, List<Sales> sales, List<Sales> paid,
                            List<SalesOrderRepository.Outstanding> outstanding,
                            Pipeline pipeline, Long dispatch, Long drafts, Long counts, Long activeProducts,
                            Long registrations, List<Activity> recent, Store store, List<Leader> leaders) {}

    public record Activity(String kind, long id, String reference, Instant at) {}
    public record Store(long published, long unavailable, long missingImages, String url) {}
    public record Leader(long id, String name, String unit, String currency, BigDecimal quantity,
                         BigDecimal value, String image) {}

    private record Scope(boolean all, Set<Long> ids) {
        boolean visible() { return all || !ids.isEmpty(); }
    }

    private Scope scope(CompanyContext ctx, Long branch, Permission... permissions) {
        if (branch == null && ctx.ownerPermissions().containsAll(List.of(permissions))) {
            return new Scope(true, Set.of());
        }
        Set<Long> ids = new HashSet<>();
        for (Long id : branch == null ? ctx.branchIds() : Set.of(branch)) {
            if (Arrays.stream(permissions).allMatch(p -> ctx.can(p, id))) ids.add(id);
        }
        return new Scope(false, ids);
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(Long branch, String period) {
        var ctx = CompanyContextHolder.require();
        if (!ctx.features().contains("ANALYTICS")) throw new ForbiddenException("Analytics unavailable");
        if (branch != null && !ctx.canAccessBranch(branch)) throw new ForbiddenException("Branch unavailable");
        Long company = ctx.companyId();
        ZoneId zone;
        try {
            zone = ZoneId.of(em.find(Company.class, company).getTimezone());
        } catch (DateTimeException invalid) {
            zone = ZoneId.of("UTC");
        }
        var now = ZonedDateTime.now(zone);
        var today = now.toLocalDate();
        var start = switch (period) {
            case "today" -> today;
            case "week" -> today.with(DayOfWeek.MONDAY);
            case "month" -> today.withDayOfMonth(1);
            case "30" -> today.minusDays(29);
            default -> throw new BusinessRuleException("Invalid period");
        };
        int days = (int) (today.toEpochDay() - start.toEpochDay()) + 1;
        int shift = switch (period) {
            case "week" -> 7;
            case "month" -> start.minusMonths(1).lengthOfMonth();
            case "30" -> 30;
            default -> 1;
        };
        Instant previousStart = start.minusDays(shift).atStartOfDay(zone).toInstant();
        Instant previousEnd = days > shift ? start.atStartOfDay(zone).toInstant() : now.minusDays(shift).toInstant();
        var payments = scope(ctx, branch, PAYMENT_VIEW);
        var both = scope(ctx, branch, ORDER_VIEW, PAYMENT_VIEW);
        var orderScope = scope(ctx, branch, ORDER_VIEW);
        var receptionScope = scope(ctx, branch, RECEPTION_VIEW);
        var catalog = scope(ctx, branch, PRODUCT_VIEW);
        var ranked = scope(ctx, branch, PRODUCT_VIEW, ORDER_VIEW);
        return new Dashboard(zone, start, start.atStartOfDay(zone).toInstant(), now.toInstant(),
                payments.visible() ? sales(false, company, payments, start, days, now, previousStart, previousEnd) : null,
                both.visible() ? sales(true, company, both, start, days, now, previousStart, previousEnd) : null,
                both.visible() ? orders.outstanding(company, both.all, both.ids) : null,
                pipeline(ctx, orderScope, both.visible(), start, days, now),
                count(company, orderScope, "SalesOrder", "in (PLACED, PARTIALLY_SHIPPED)"),
                count(company, receptionScope, "Reception", "= DRAFT"),
                count(company, scope(ctx, branch, STOCK_COUNT_VIEW), "StockCount", "= OPEN"),
                catalog.visible() ? em.createQuery(
                        "select count(p) from Product p where p.companyId = :company and p.status = ACTIVE and p.productType <> 'PROPERTY'", Long.class)
                        .setParameter("company", company).getSingleResult() : null,
                ctx.isOwner() && orderScope.visible() ? registrations(company, orderScope, today.atStartOfDay(zone).toInstant(), now.toInstant()) : null,
                recent(company, orderScope, payments, receptionScope),
                catalog.visible() && ctx.ownerPermissions().contains(INVENTORY_VIEW) ? store(company) : null,
                ranked.visible() ? leaders(company, ranked, start.atStartOfDay(zone).toInstant(), now.toInstant()) : null);
    }

    private Long registrations(long company, Scope scope, Instant from, Instant until) {
        return em.createQuery("""
                select count(c) from Customer c where c.registeringCompany=:company
                and (:all=true or c.registeringBranch in :ids) and c.createdAt>=:from and c.createdAt<:until
                """, Long.class).setParameter("company", company).setParameter("all", scope.all)
                .setParameter("ids", scope.ids).setParameter("from", from).setParameter("until", until).getSingleResult();
    }

    private List<Activity> recent(long company, Scope orders, Scope payments, Scope receptions) {
        List<Activity> events = new ArrayList<>();
        latest(events, company, orders, "Order placed", "SalesOrder", "placedAt", "");
        latest(events, company, payments, "Payment received", "Payment", "receivedAt", " and r.status=RECEIVED");
        latest(events, company, receptions, "Reception posted", "Reception", "updatedAt", " and r.status=POSTED");
        return events.stream().sorted(Comparator.comparing(Activity::at).reversed()).limit(6).toList();
    }

    private void latest(List<Activity> events, long company, Scope scope, String kind, String entity,
                        String timestamp, String condition) {
        if (!scope.visible()) return;
        em.createQuery("select r.id,r.reference,r." + timestamp + " from " + entity +
                " r where r.companyId=:company and (:all=true or r.branchId in :ids)" + condition +
                " order by r." + timestamp + " desc,r.id desc", Object[].class)
                .setParameter("company", company).setParameter("all", scope.all).setParameter("ids", scope.ids)
                .setMaxResults(6).getResultList().forEach(row ->
                        events.add(new Activity(kind, (Long)row[0], (String)row[1], (Instant)row[2])));
    }

    private Store store(long company) {
        return db.sql("""
                select c.storefront_slug, count(p.id) as enabled,
                       count(case when stock.available>0 and stock.price>0 then 1 end) as published,
                       count(case when p.id is not null and nullif(trim(p.image_url),'') is null
                          and i.product_id is null then 1 end) as missing
                from company c
                left join product p on p.company_id=c.id and p.online and p.status='ACTIVE'
                left join product_image i on i.product_id=p.id and i.sort_order=0
                left join (
                """ + MarketplaceStock.BY_PRODUCT + " and l.company_id=:company " + MarketplaceStock.GROUP + """
                ) stock on stock.product_id=p.id and stock.company_id=c.id
                where c.id=:company and """ + " " + CompanyLookup.ONLINE_SELLER + " group by c.storefront_slug")
                .param("company", company).query((rs, n) -> {
                    String slug = rs.getString("storefront_slug");
                    long live = rs.getLong("published");
                    String url = origin.matches("https://[A-Za-z0-9.-]+(:[0-9]+)?") && slug != null
                            ? origin + "/store/" + org.springframework.web.util.UriUtils.encodePathSegment(slug, java.nio.charset.StandardCharsets.UTF_8)
                            : null;
                    return new Store(live, rs.getLong("enabled") - live, rs.getLong("missing"), url);
                }).optional().orElse(null);
    }

    private List<Leader> leaders(long company, Scope scope, Instant from, Instant until) {
        var query = db.sql("""
                select * from (
                  select p.id,p.name,p.unit,o.currency,sum(l.quantity) as units,sum(l.line_total) as amount,p.image_url,
                         row_number() over(partition by o.currency order by sum(l.line_total) desc,p.id) as ranking
                  from sales_order o join order_line l on l.order_id=o.id and l.company_id=o.company_id and l.branch_id=o.branch_id
                  join product_variant v on v.id=l.variant_id
                  join product p on p.id=v.product_id and p.company_id=o.company_id
                  where o.company_id=:company and o.status <> 'CANCELLED' and o.placed_at>=:start and o.placed_at<:finish
                """ + (scope.all ? "" : " and o.branch_id in (:branches) ") + """
                  group by p.id,p.name,p.unit,o.currency,p.image_url
                ) ranked where ranking<=5 order by currency,ranking
                """).param("company", company).param("start", java.sql.Timestamp.from(from))
                .param("finish", java.sql.Timestamp.from(until));
        if (!scope.all) query.param("branches", scope.ids);
        var rows = query.query((rs, n) -> new Leader(rs.getLong("id"), rs.getString("name"),
                rs.getString("unit"), rs.getString("currency"), rs.getBigDecimal("units"),
                rs.getBigDecimal("amount"), rs.getString("image_url"))).list();
        var urls = images.primaryUrls(rows.stream().map(Leader::id).toList());
        return rows.stream().map(r -> new Leader(r.id, r.name, r.unit, r.currency, r.quantity, r.value,
                urls.getOrDefault(r.id, r.image))).toList();
    }

    private Pipeline pipeline(CompanyContext ctx, Scope scope, boolean payments, LocalDate start, int days, ZonedDateTime now) {
        if (!scope.visible()) return null;
        var statuses = new EnumMap<OrderStatus, Long>(OrderStatus.class);
        var volume = new ArrayList<>(Collections.nCopies(days, 0L));
        long unpaid = 0, reserved = 0;
        for (var order : orders.performance(ctx.companyId(), scope.all, scope.ids,
                start.atStartOfDay(now.getZone()).toInstant(), now.toInstant())) {
            statuses.merge(order.getStatus(), 1L, Long::sum);
            int day = (int) (order.getPlacedAt().atZone(now.getZone()).toLocalDate().toEpochDay() - start.toEpochDay());
            volume.set(day, volume.get(day) + 1);
            if (ctx.can(PAYMENT_VIEW, order.getBranchId()) && order.getStatus() != OrderStatus.CANCELLED
                    && order.getTotal().compareTo(Objects.requireNonNullElse(order.getCollected(), BigDecimal.ZERO)) > 0) {
                unpaid++;
                if (order.getStatus() == OrderStatus.PLACED) reserved++;
            }
        }
        return new Pipeline(statuses, volume, payments ? unpaid : null, payments ? reserved : null);
    }

    private Long count(Long company, Scope scope, String entity, String condition) {
        if (!scope.visible()) return null;
        return em.createQuery("select count(r) from " + entity + " r where r.companyId = :company "
                        + "and (:all = true or r.branchId in :ids) and r.status " + condition, Long.class)
                .setParameter("company", company).setParameter("all", scope.all)
                .setParameter("ids", scope.ids).getSingleResult();
    }

    private List<Sales> sales(boolean paid, Long company, Scope scope, LocalDate start, int days, ZonedDateTime now,
                              Instant previousStart, Instant previousEnd) {
        Instant from = start.atStartOfDay(now.getZone()).toInstant();
        // Use the final non-voided receipt to date a fully paid order. Earlier installments
        // still contribute to settlement even when received before the comparison window.
        String query = paid ? """
                select o.currency, max(p.receivedAt), o.total, o.total - o.taxTotal,
                       (select sum(l.unitCost * l.quantity) from OrderLine l where l.order.id = o.id),
                       case when o.checkoutKey is not null then 'POS'
                            when o.shipRecipient is not null then 'Marketplace' else 'Other' end
                from SalesOrder o
                join Payment p on p.companyId = o.companyId and p.branchId = o.branchId and p.orderId = o.id
                where o.companyId = :company and (:all = true or o.branchId in :ids)
                  and o.status <> CANCELLED and p.status = RECEIVED
                  and o.id in (select recent.orderId from Payment recent where recent.companyId = :company
                    and recent.status = RECEIVED and recent.receivedAt >= :previous and recent.receivedAt < :end)
                group by o.id, o.currency, o.total, o.taxTotal, o.checkoutKey, o.shipRecipient
                having sum(p.amount) = o.total and
                  ((max(p.receivedAt) >= :from and max(p.receivedAt) < :end)
                  or (max(p.receivedAt) >= :previous and max(p.receivedAt) < :until))
                """ : """
                select p.currency, p.receivedAt, p.amount from Payment p
                where p.companyId = :company and (:all = true or p.branchId in :ids) and p.status = RECEIVED
                and ((p.receivedAt >= :from and p.receivedAt < :end)
                  or (p.receivedAt >= :previous and p.receivedAt < :until))
                """;
        var rows = em.createQuery(query, Object[].class).setParameter("company", company).setParameter("all", scope.all)
                .setParameter("ids", scope.ids).setParameter("from", from).setParameter("end", now.toInstant())
                .setParameter("previous", previousStart).setParameter("until", previousEnd);
        Map<String, Sales> totals = new TreeMap<>();
        try (var stream = rows.getResultStream()) {
            stream.forEach(row -> {
                String currency = (String) row[0];
                Instant at = (Instant) row[1];
                BigDecimal amount = (BigDecimal) row[2];
                BigDecimal net = paid ? (BigDecimal) row[3] : BigDecimal.ZERO;
                BigDecimal profit = paid ? net.subtract((BigDecimal) row[4]) : BigDecimal.ZERO;
                Sales s = totals.computeIfAbsent(currency, c ->
                        new Sales(c, new ArrayList<>(Collections.nCopies(days, BigDecimal.ZERO)), BigDecimal.ZERO, 0,
                                paid ? new ArrayList<>(Collections.nCopies(days, BigDecimal.ZERO)) : null,
                                paid ? new ArrayList<>(Collections.nCopies(days, BigDecimal.ZERO)) : null,
                                BigDecimal.ZERO, BigDecimal.ZERO, new TreeMap<>()));
                if (at.isBefore(from)) {
                    totals.put(currency, new Sales(currency, s.daily, s.previous.add(amount), s.count,
                            s.net, s.profit, s.previousNet.add(net), s.previousProfit.add(profit), s.channels));
                } else {
                    int index = (int) (at.atZone(now.getZone()).toLocalDate().toEpochDay() - start.toEpochDay());
                    s.daily.set(index, s.daily.get(index).add(amount));
                    if (paid) {
                        s.channels.merge((String) row[5], net, BigDecimal::add);
                        s.net.set(index, s.net.get(index).add(net));
                        s.profit.set(index, s.profit.get(index).add(profit));
                    }
                    totals.put(currency, new Sales(currency, s.daily, s.previous, s.count + 1,
                            s.net, s.profit, s.previousNet, s.previousProfit, s.channels));
                }
            });
        }
        return List.copyOf(totals.values());
    }
}
