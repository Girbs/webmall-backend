package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.identity.api.CustomerLookup;
import com.webmall.identity.api.CustomerLookup.CustomerSummary;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private List<OrderView> views(Long companyId, List<SalesOrder> found) {
        Set<Long> productIds = found.stream().flatMap(o -> o.getLines().stream()).map(OrderLine::getProductId)
                .collect(Collectors.toSet());
        Map<Long, Product> byId = products.byIds(companyId, productIds);
        Map<Long, CustomerSummary> shoppers = customers.summaries(
                found.stream().map(SalesOrder::getCustomerId).collect(Collectors.toSet()));
        return found.stream().map(o -> OrderViews.forCompany(o, shoppers.get(o.getCustomerId()), byId)).toList();
    }
}
