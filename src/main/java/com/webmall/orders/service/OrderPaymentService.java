package com.webmall.orders.service;

import com.webmall.orders.api.OrderView;
import com.webmall.orders.api.PaymentRequest;
import com.webmall.orders.api.RefundRequest;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.PaymentStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.StockGateway;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * The money side of an order: recording that the customer paid, and refunding a completed order. A refund puts the
 * units back on the shelf only when the person asks for it (a returned item may be damaged). Both lock the order, so a
 * payment or a refund is recorded once.
 */
@Service
public class OrderPaymentService {

    private final SalesOrderRepository orders;
    private final OrderSteps steps;
    private final OrderViews views;
    private final StockGateway stock;
    private final AccessPolicy accessPolicy;

    public OrderPaymentService(SalesOrderRepository orders, OrderSteps steps, OrderViews views, StockGateway stock,
                               AccessPolicy accessPolicy) {
        this.orders = orders;
        this.steps = steps;
        this.views = views;
        this.stock = stock;
        this.accessPolicy = accessPolicy;
    }

    /** The customer paid. Possible once, while the order is not cancelled or refunded. */
    @Transactional
    public OrderView pay(Long id, PaymentRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_PROCESS);
        SalesOrder order = steps.lock(ctx, id);
        if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.REFUNDED) {
            throw new BusinessRuleException(order.getReference() + " is " + OrderSteps.label(order.getStatus())
                    + " and cannot be paid");
        }
        if (order.getPaymentStatus() != PaymentStatus.UNPAID) {
            throw new BusinessRuleException(order.getReference() + " is already paid");
        }
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPaymentMethod(request.method());
        order.setPaidAt(Instant.now());
        steps.record(ctx, order, "PAID", "Payment received by " + OrderSteps.label(request.method()));
        return views.view(ctx, orders.saveAndFlush(order));
    }

    /** Gives the customer's money back for a completed order; the units go back on the shelf only when asked to. */
    @Transactional
    public OrderView refund(Long id, RefundRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_REFUND);
        SalesOrder order = steps.lock(ctx, id);
        OrderSteps.requireStatus(order, "refunded", OrderStatus.COMPLETED);
        if (request.restock()) {
            stock.returnToStock(order.getLocationId(), SalesOrder.SOURCE, order.getId(), order.getReference(),
                    OrderSteps.stockLines(order));
        }
        order.setStatus(OrderStatus.REFUNDED);
        order.setRefundedAt(Instant.now());
        order.setRefundedBy(ctx.email());
        order.setRefundReason(OrderSupport.clean(request.reason()));
        order.setRestocked(request.restock());
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            order.setPaymentStatus(PaymentStatus.REFUNDED);
        }
        steps.record(ctx, order, "REFUNDED", "Refunded" + (request.restock() ? " and put back in stock" : "")
                + ": " + order.getRefundReason());
        return views.view(ctx, orders.saveAndFlush(order));
    }
}
