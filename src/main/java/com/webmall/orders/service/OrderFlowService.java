package com.webmall.orders.service;

import com.webmall.orders.api.OrderReasonRequest;
import com.webmall.orders.api.OrderView;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.PaymentStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.repository.SalesOrderRepository;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.StockGateway;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Moving an order towards the customer: confirm (the units are reserved), pack, complete (they leave stock) or cancel
 * (the reservation is released). Every step locks the order row, so two people cannot confirm or cancel it twice, and
 * runs in one transaction with the stock change, so the order and the stock either both move or neither does.
 * Stock is only reached through {@link StockGateway}.
 */
@Service
public class OrderFlowService {

    private final SalesOrderRepository orders;
    private final OrderSteps steps;
    private final OrderViews views;
    private final OrderSupport support;
    private final StockGateway stock;
    private final AccessPolicy accessPolicy;

    public OrderFlowService(SalesOrderRepository orders, OrderSteps steps, OrderViews views, OrderSupport support,
                            StockGateway stock, AccessPolicy accessPolicy) {
        this.orders = orders;
        this.steps = steps;
        this.views = views;
        this.support = support;
        this.stock = stock;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public OrderView confirm(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        SalesOrder order = steps.lock(ctx, id);
        OrderSteps.requireStatus(order, "confirmed", OrderStatus.PENDING);
        confirmLocked(ctx, order);
        return views.view(ctx, orders.saveAndFlush(order));
    }

    /** Reserves the order's units and marks it confirmed. The caller holds the order lock (or has just created it). */
    void confirmLocked(MerchantContext ctx, SalesOrder order) {
        support.writable(ctx, order.getLocationId());
        stock.reserve(order.getLocationId(), SalesOrder.SOURCE, order.getId(), OrderSteps.stockLines(order));
        order.setStatus(OrderStatus.CONFIRMED);
        order.setConfirmedAt(Instant.now());
        steps.record(ctx, order, "CONFIRMED", "Confirmed: " + order.units() + " unit(s) reserved");
    }

    @Transactional
    public OrderView pack(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        SalesOrder order = steps.lock(ctx, id);
        OrderSteps.requireStatus(order, "packed", OrderStatus.CONFIRMED);
        order.setStatus(OrderStatus.PACKED);
        order.setPackedAt(Instant.now());
        steps.record(ctx, order, "PACKED", "Packed and ready to hand over");
        return views.view(ctx, orders.saveAndFlush(order));
    }

    /** Hands the order over: the reserved units leave stock as sales. */
    @Transactional
    public OrderView complete(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        SalesOrder order = steps.lock(ctx, id);
        OrderSteps.requireStatus(order, "completed", OrderStatus.CONFIRMED, OrderStatus.PACKED);
        stock.fulfilReservation(SalesOrder.SOURCE, order.getId(), order.getReference());
        order.setStatus(OrderStatus.COMPLETED);
        order.setCompletedAt(Instant.now());
        steps.record(ctx, order, "COMPLETED", "Completed: " + order.units() + " unit(s) left stock");
        return views.view(ctx, orders.saveAndFlush(order));
    }

    /** Calls the order off before it is handed over. Reserved units go back to being available. */
    @Transactional
    public OrderView cancel(Long id, OrderReasonRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_CANCEL);
        SalesOrder order = steps.lock(ctx, id);
        OrderSteps.requireStatus(order, "cancelled", OrderStatus.PENDING, OrderStatus.CONFIRMED, OrderStatus.PACKED);
        if (order.getStatus().holdsStock()) {
            stock.releaseReservation(SalesOrder.SOURCE, order.getId());
        }
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledAt(Instant.now());
        order.setCancelledBy(ctx.email());
        order.setCancelReason(OrderSupport.clean(request.reason()));
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            order.setPaymentStatus(PaymentStatus.REFUNDED);
        }
        steps.record(ctx, order, "CANCELLED", "Cancelled: " + order.getCancelReason());
        return views.view(ctx, orders.saveAndFlush(order));
    }
}
