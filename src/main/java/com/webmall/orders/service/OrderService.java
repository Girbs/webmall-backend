package com.webmall.orders.service;

import com.webmall.location.api.LocationView;
import com.webmall.merchant.api.MerchantView;
import com.webmall.orders.api.OrderPreview;
import com.webmall.orders.api.OrderRequest;
import com.webmall.orders.api.OrderView;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Creating, editing and reading one order. An order can be edited while it is pending; confirming it (here or later,
 * see {@link OrderFlowService}) reserves the stock. Prices default to the catalog, and changing a price or a tax rate
 * on an order needs the catalog permission, so staff cannot give discounts the owner never agreed to.
 */
@Service
public class OrderService {

    static final String PREFIX = "ORD";

    private final SalesOrderRepository orders;
    private final OrderViews views;
    private final OrderSupport support;
    private final OrderFiller filler;
    private final OrderSteps steps;
    private final OrderFlowService flow;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public OrderService(SalesOrderRepository orders, OrderViews views, OrderSupport support, OrderFiller filler,
                        OrderSteps steps, OrderFlowService flow, DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.orders = orders;
        this.views = views;
        this.support = support;
        this.filler = filler;
        this.steps = steps;
        this.flow = flow;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public OrderView create(OrderRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        LocationView location = support.writable(ctx, request.locationId());
        MerchantView merchant = support.merchant(ctx.merchantId());
        SalesOrder order = new SalesOrder(ctx.merchantId(), numbers.next(ctx.merchantId(), PREFIX), location.id());
        order.setCurrency(merchant.currency());
        order.setPricesIncludeTax(merchant.pricesIncludeTax());
        filler.fill(ctx, merchant, order, request);
        SalesOrder saved = orders.saveAndFlush(order); // the stock reservation needs the order id as its source
        steps.record(ctx, saved, "CREATED", "Order created for " + saved.getCustomerName());
        if (request.confirm()) {
            flow.confirmLocked(ctx, saved);
            saved = orders.saveAndFlush(saved);
        }
        return views.view(ctx, saved);
    }

    @Transactional
    public OrderView update(Long id, OrderRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        SalesOrder order = steps.lock(ctx, id);
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessRuleException(order.getReference() + " is "
                    + order.getStatus().name().toLowerCase(Locale.ROOT) + " and can no longer be edited");
        }
        if (request.version() != null && !request.version().equals(order.getVersion())) {
            throw new BusinessRuleException("This order was changed by someone else. Reload it and try again.");
        }
        order.setLocationId(support.writable(ctx, request.locationId()).id());
        filler.fill(ctx, support.merchant(ctx.merchantId()), order, request);
        SalesOrder saved = orders.saveAndFlush(order);
        steps.record(ctx, saved, "UPDATED", "Order edited");
        if (request.confirm()) {
            flow.confirmLocked(ctx, saved);
            saved = orders.saveAndFlush(saved);
        }
        return views.view(ctx, saved);
    }

    /** The figures of a form that is not saved yet, with exactly the rules a real order gets. Nothing is stored. */
    @Transactional(readOnly = true)
    public OrderPreview preview(OrderRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        MerchantView merchant = support.merchant(ctx.merchantId());
        SalesOrder draft = new SalesOrder(ctx.merchantId(), "PREVIEW", support.writable(ctx, request.locationId()).id());
        draft.setCurrency(merchant.currency());
        draft.setPricesIncludeTax(merchant.pricesIncludeTax());
        filler.fill(ctx, merchant, draft, request);
        List<OrderPreview.Line> lines = draft.getLines().stream().map(l -> new OrderPreview.Line(l.getVariantId(),
                l.getUnitPrice(), l.getTaxRate(), l.getLineNet(), l.getLineTax(), l.getLineTotal())).toList();
        return new OrderPreview(draft.getCurrency(), draft.isPricesIncludeTax(), draft.getSubtotalNet(),
                draft.getTaxTotal(), draft.getTotal(), draft.units(), lines);
    }

    @Transactional(readOnly = true)
    public OrderView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_VIEW);
        SalesOrder order = orders.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Order", id));
        if (!ctx.canAccessLocation(order.getLocationId())) {
            throw new NotFoundException("Order", id);
        }
        return views.view(ctx, order);
    }
}
