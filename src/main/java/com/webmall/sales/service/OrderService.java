package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.identity.api.CustomerLookup.CustomerSummary;
import com.webmall.identity.api.CustomerLookup;
import com.webmall.sales.api.OrderDtos.OrderSummary;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The company's side of orders. A company never owns a customer: it sees the shopper only through the orders placed
 * with it, and only in the branches where the person holds the permission (ORDER_VIEW to look, ORDER_MANAGE to cancel).
 * Cancelling returns the reserved stock to its lots.
 */
@Service
public class OrderService {

    private final SalesOrderRepository orders;
    private final OrderCanceller canceller;
    private final ProductLookup products;
    private final CustomerLookup customers;
    private final AccessPolicy accessPolicy;

    public OrderService(SalesOrderRepository orders, OrderCanceller canceller, ProductLookup products,
                        CustomerLookup customers, AccessPolicy accessPolicy) {
        this.orders = orders;
        this.canceller = canceller;
        this.products = products;
        this.customers = customers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<OrderView> unpaid() {
        CompanyContext ctx = CompanyContextHolder.require();
        var scope = accessPolicy.branchScope(Permission.ORDER_VIEW);
        var payments = accessPolicy.branchScope(Permission.PAYMENT_VIEW);
        var branches = scope.all() ? payments.branchIds() : scope.branchIds().stream()
                .filter(payments::contains).collect(Collectors.toSet());
        boolean all = scope.all() && payments.all();
        if (!all && branches.isEmpty()) return List.of();
        return views(ctx.companyId(), orders.unpaid(ctx.companyId(), all, branches));
    }

    @Transactional(readOnly = true)
    public List<OrderView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.ORDER_VIEW);
        List<SalesOrder> found = scope.all()
                ? orders.findByCompanyIdOrderByIdDesc(ctx.companyId())
                : orders.findByCompanyIdAndBranchIdInOrderByIdDesc(ctx.companyId(), scope.branchIds());
        return views(ctx.companyId(), found);
    }

    @Transactional(readOnly = true)
    public OrderView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        SalesOrder order = orders.findByIdAndCompanyId(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Order", id));
        if (!accessPolicy.branchScope(Permission.ORDER_VIEW).contains(order.getBranchId())) {
            throw new ForbiddenException("You do not work in the branch that fulfils this order");
        }
        return views(ctx.companyId(), List.of(order)).get(0);
    }

    /** Cancelling twice is harmless; an order that has started shipping can no longer be cancelled (409). */
    @Transactional
    public OrderView cancel(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        SalesOrder order = orders.findForUpdateOfCompany(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Order", id));
        accessPolicy.requireBranchPermission(Permission.ORDER_MANAGE, order.getBranchId());
        return views(ctx.companyId(), List.of(canceller.cancel(order))).get(0);
    }

    /** Rolling 24-hour buckets. Order value includes tax and excludes cancellations, regardless of payment. */
    @Transactional(readOnly = true)
    public List<OrderSummary> summary(Long branchId, int days) {
        if (days != 7 && days != 30 && days != 90) throw new BusinessRuleException("Choose 7, 30 or 90 days");
        BranchScope scope = accessPolicy.branchScope(Permission.ORDER_VIEW);
        if (branchId != null) accessPolicy.requireBranchPermission(Permission.ORDER_VIEW, branchId);
        Instant end = Instant.now();
        Instant start = end.minus(days, ChronoUnit.DAYS);
        CompanyContext ctx = CompanyContextHolder.require();
        var facts = orders.performance(ctx.companyId(), branchId == null && scope.all(),
                branchId == null ? scope.branchIds() : Set.of(branchId), start.minus(days, ChronoUnit.DAYS), end);
        record Key(Long branch, String currency) {}
        var groups = facts.stream().collect(Collectors.groupingBy(r -> new Key(r.getBranchId(), r.getCurrency()),
                LinkedHashMap::new, Collectors.toList()));
        return groups.entrySet().stream().map(entry -> {
            var daily = new ArrayList<>(Collections.nCopies(days, BigDecimal.ZERO));
            Set<Long> customers = new HashSet<>();
            long pending = 0, shipped = 0, cancelled = 0;
            boolean paymentsVisible = ctx.can(Permission.PAYMENT_VIEW, entry.getKey().branch());
            BigDecimal collected = BigDecimal.ZERO;
            BigDecimal tax = BigDecimal.ZERO, previous = BigDecimal.ZERO;
            for (var row : entry.getValue()) {
                if (row.getPlacedAt().isBefore(start)) {
                    if (row.getStatus() != OrderStatus.CANCELLED) previous = previous.add(row.getTotal());
                    continue;
                }
                if (row.getStatus() == OrderStatus.CANCELLED) {
                    cancelled++;
                    continue;
                }
                if (row.getStatus() == OrderStatus.SHIPPED) shipped++;
                else pending++;
                if (row.getCustomerId() != null) customers.add(row.getCustomerId());
                int day = (int) ChronoUnit.DAYS.between(start, row.getPlacedAt());
                daily.set(day, daily.get(day).add(row.getTotal()));
                tax = tax.add(row.getTaxTotal());
                if (paymentsVisible && row.getCollected() != null) collected = collected.add(row.getCollected());
            }
            BigDecimal gross = daily.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            return new OrderSummary(entry.getKey().branch(), entry.getKey().currency(), pending + shipped, pending,
                    shipped, cancelled, customers.size(), gross, tax, previous, paymentsVisible ? collected : null,
                    paymentsVisible ? gross.subtract(collected) : null, gross.subtract(tax), daily);
        }).toList();
    }

    private List<OrderView> views(Long companyId, List<SalesOrder> found) {
        Set<Long> productIds = found.stream().flatMap(o -> o.getLines().stream()).map(OrderLine::getProductId)
                .collect(Collectors.toSet());
        Map<Long, Product> byId = products.byIds(companyId, productIds);
        Map<Long, CustomerSummary> shoppers = customers.summaries(
                found.stream().map(SalesOrder::getCustomerId).filter(java.util.Objects::nonNull).collect(Collectors.toSet()));
        return found.stream().map(o -> OrderViews.forCompany(o, o.getCustomerId() == null ? null : shoppers.get(o.getCustomerId()), byId)).toList();
    }
}
