package com.webmall.orders.service;

import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.domain.SalesOrderEvent;
import com.webmall.orders.repository.SalesOrderEventRepository;
import com.webmall.orders.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.MerchantContext;
import com.webmall.stock.api.StockLineRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/** What every order step needs: the locked order inside the caller's scope, the status rule, the history line. */
@Component
class OrderSteps {

    private final SalesOrderRepository orders;
    private final SalesOrderEventRepository events;

    OrderSteps(SalesOrderRepository orders, SalesOrderEventRepository events) {
        this.orders = orders;
        this.events = events;
    }

    /** The order of this merchant, locked until the transaction ends. Outside the caller's locations it is a 404. */
    SalesOrder lock(MerchantContext ctx, Long id) {
        SalesOrder order = orders.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Order", id));
        if (!ctx.canAccessLocation(order.getLocationId())) {
            throw new NotFoundException("Order", id);
        }
        return order;
    }

    static void requireStatus(SalesOrder order, String action, OrderStatus... allowed) {
        for (OrderStatus status : allowed) {
            if (order.getStatus() == status) {
                return;
            }
        }
        throw new BusinessRuleException(order.getReference() + " is " + label(order.getStatus())
                + " and cannot be " + action);
    }

    static List<StockLineRequest> stockLines(SalesOrder order) {
        return order.getLines().stream().map(l -> new StockLineRequest(l.getVariantId(), l.getQuantity())).toList();
    }

    void record(MerchantContext ctx, SalesOrder order, String type, String message) {
        events.save(new SalesOrderEvent(ctx.merchantId(), order.getId(), type, message, ctx.email()));
    }

    static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
