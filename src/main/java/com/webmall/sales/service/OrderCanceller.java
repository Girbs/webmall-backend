package com.webmall.sales.service;

import com.webmall.inventory.service.BranchStockGuard;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Cancelling an order gives its reserved stock back, so it is a stock movement of the fulfilment branch: it passes
 * through the same gate as every other movement (and is refused while that branch is being counted). Both the shopper
 * and the company cancel through here. The caller has already locked the order and checked who may cancel it.
 *
 * There is no refund in the model, so an order that has money received against it cannot be cancelled until those
 * payments are voided: stock must never be given back while the company still holds the customer's money.
 */
@Component
class OrderCanceller {
    private final com.webmall.rewards.Rewards rewards;
    private final OrderActivity activity;

    private final BranchStockGuard guard;
    private final SalesOrderRepository orders;
    private final PaymentRepository payments;

    OrderCanceller(com.webmall.rewards.Rewards rewards, BranchStockGuard guard, SalesOrderRepository orders, PaymentRepository payments, OrderActivity activity) {
        this.rewards=rewards;
        this.activity=activity;
        this.guard = guard;
        this.orders = orders;
        this.payments = payments;
    }

    /** Cancelling twice is harmless: the second call returns the order as it already is. */
    SalesOrder cancel(SalesOrder order) {
        return cancel(order,"CANCELLED",null);
    }

    SalesOrder cancel(SalesOrder order,String stage,String reason) {
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return order;
        }
        if (order.getStatus() != OrderStatus.PLACED) {
            throw new BusinessRuleException("An order that has started shipping can no longer be cancelled");
        }
        if (payments.receivedFor(order.getId()).signum() > 0) {
            throw new BusinessRuleException("Money was received for this order: void its payments before cancelling it");
        }
        if ("COMPLETED".equals(order.getStage()) && !"SALE".equals(order.getOrderType()))
            throw new BusinessRuleException("Completed services cannot be cancelled");
        if (order.getLines().stream().anyMatch(l -> l.getStockId()!=null)) guard.enter(order.getCompanyId(), order.getBranchId());
        if(order.getStage()!=null) {
            if (order.isScheduled()) activity.releaseBookings(order.getId());
            order.setStage(stage);
            activity.deadline(order,null);
            activity.record(order,stage,reason,true,true);
        }
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledAt(Instant.now());
        rewards.release(order.getId());
        return orders.saveAndFlush(order);
    }
}
