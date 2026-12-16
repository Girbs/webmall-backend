package com.webmall.orders.service;

import com.webmall.location.api.LocationView;
import com.webmall.orders.api.OrderView;
import com.webmall.orders.api.OrderSummary;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.PaymentStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.repository.SalesOrderEventRepository;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Builds the read models. {@code actions} is computed from the status and the caller's permissions. */
@Component
class OrderViews {

    private final OrderSupport support;
    private final SalesOrderEventRepository events;

    OrderViews(OrderSupport support, SalesOrderEventRepository events) {
        this.support = support;
        this.events = events;
    }

    OrderView view(MerchantContext ctx, SalesOrder o) {
        LocationView place = support.allLocations(ctx.merchantId()).get(o.getLocationId());
        List<OrderView.Line> lines = o.getLines().stream().map(l -> new OrderView.Line(l.getId(), l.getVariantId(),
                l.getSku(), l.getProductName(), l.getOptionLabel(), l.getQuantity(), l.getUnitPrice(), l.getTaxRate(),
                l.getLineNet(), l.getLineTax(), l.getLineTotal())).toList();
        List<OrderView.Event> history = events
                .findByMerchantIdAndOrderIdOrderByCreatedAtAscIdAsc(ctx.merchantId(), o.getId()).stream()
                .map(e -> new OrderView.Event(e.getEventType(), e.getMessage(), e.getCreatedAt(), e.getCreatedBy()))
                .toList();
        return new OrderView(o.getId(), o.getReference(), o.getStatus().name(), o.getChannel().name(),
                o.getFulfilment().name(), o.getCustomerName(), o.getCustomerEmail(), o.getCustomerPhone(),
                o.getDeliveryAddress(), o.getNotes(), o.getLocationId(), place == null ? null : place.name(),
                o.getCurrency(), o.isPricesIncludeTax(), o.getSubtotalNet(), o.getTaxTotal(), o.getTotal(),
                o.getPaymentStatus().name(), o.getPaymentMethod() == null ? null : o.getPaymentMethod().name(),
                o.getPaidAt(), o.getConfirmedAt(), o.getPackedAt(), o.getCompletedAt(), o.getCancelledAt(),
                o.getCancelledBy(), o.getCancelReason(), o.getRefundedAt(), o.getRefundedBy(), o.getRefundReason(),
                o.isRestocked(), o.units(), lines, history, actions(ctx, o), o.getCreatedAt(), o.getCreatedBy(),
                o.getUpdatedAt(), o.getVersion());
    }

    List<OrderSummary> summaries(MerchantContext ctx, List<SalesOrder> rows) {
        Map<Long, LocationView> places = support.allLocations(ctx.merchantId());
        return rows.stream().map(o -> {
            LocationView place = places.get(o.getLocationId());
            return new OrderSummary(o.getId(), o.getReference(), o.getStatus().name(), o.getChannel().name(),
                    o.getFulfilment().name(), o.getCustomerName(), o.getLocationId(),
                    place == null ? null : place.name(), o.units(), o.getLines().size(), o.getCurrency(),
                    o.getTotal(), o.getPaymentStatus().name(), o.getCreatedAt(), o.getCreatedBy());
        }).toList();
    }

    /** What the caller may do with the order right now. The services check the same rules again on every step. */
    static OrderView.Actions actions(MerchantContext ctx, SalesOrder o) {
        OrderStatus s = o.getStatus();
        boolean process = ctx.can(Permission.ORDER_PROCESS);
        boolean payable = s != OrderStatus.CANCELLED && s != OrderStatus.REFUNDED
                && o.getPaymentStatus() == PaymentStatus.UNPAID;
        return new OrderView.Actions(
                process && s == OrderStatus.PENDING,
                process && s == OrderStatus.PENDING,
                process && s == OrderStatus.CONFIRMED,
                process && (s == OrderStatus.CONFIRMED || s == OrderStatus.PACKED),
                ctx.can(Permission.ORDER_CANCEL) && s.isOpen(),
                ctx.can(Permission.ORDER_REFUND) && s == OrderStatus.COMPLETED,
                process && payable);
    }
}
