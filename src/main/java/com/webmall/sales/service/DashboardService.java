package com.webmall.sales.service;

import com.webmall.company.domain.Company;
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

    public DashboardService(EntityManager em, SalesOrderRepository orders) {
        this.em = em;
        this.orders = orders;
    }

    public record Sales(String currency, List<BigDecimal> daily, BigDecimal previous, long count) {}
    public record Dashboard(ZoneId zone, LocalDate start, Instant from, Instant end, List<Sales> sales, List<Sales> paid,
                            List<SalesOrderRepository.Outstanding> outstanding,
                            Long dispatch, Long drafts, Long counts, Long activeProducts) {}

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
        return new Dashboard(zone, start, start.atStartOfDay(zone).toInstant(), now.toInstant(),
                payments.visible() ? sales(false, company, payments, start, days, now, previousStart, previousEnd) : null,
                both.visible() ? sales(true, company, both, start, days, now, previousStart, previousEnd) : null,
                both.visible() ? orders.outstanding(company, both.all, both.ids) : null,
                count(company, scope(ctx, branch, ORDER_VIEW), "SalesOrder", "in (PLACED, PARTIALLY_SHIPPED)"),
                count(company, scope(ctx, branch, RECEPTION_VIEW), "Reception", "= DRAFT"),
                count(company, scope(ctx, branch, STOCK_COUNT_VIEW), "StockCount", "= OPEN"),
                ctx.can(PRODUCT_VIEW) ? em.createQuery(
                        "select count(p) from Product p where p.companyId = :company and p.status = ACTIVE", Long.class)
                        .setParameter("company", company).getSingleResult() : null);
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
                select o.currency, max(p.receivedAt), o.total from SalesOrder o
                join Payment p on p.companyId = o.companyId and p.branchId = o.branchId and p.orderId = o.id
                where o.companyId = :company and (:all = true or o.branchId in :ids)
                  and o.status <> CANCELLED and p.status = RECEIVED
                  and o.id in (select recent.orderId from Payment recent where recent.companyId = :company
                    and recent.status = RECEIVED and recent.receivedAt >= :previous and recent.receivedAt < :end)
                group by o.id, o.currency, o.total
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
                Sales s = totals.computeIfAbsent(currency, c ->
                        new Sales(c, new ArrayList<>(Collections.nCopies(days, BigDecimal.ZERO)), BigDecimal.ZERO, 0));
                if (at.isBefore(from)) {
                    totals.put(currency, new Sales(currency, s.daily, s.previous.add(amount), s.count));
                } else {
                    int index = (int) (at.atZone(now.getZone()).toLocalDate().toEpochDay() - start.toEpochDay());
                    s.daily.set(index, s.daily.get(index).add(amount));
                    totals.put(currency, new Sales(currency, s.daily, s.previous, s.count + 1));
                }
            });
        }
        return List.copyOf(totals.values());
    }
}
