package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.sales.api.PaymentDtos.CustomerPaymentView;
import com.webmall.sales.api.ShipmentDtos.CustomerShipmentLineView;
import com.webmall.sales.api.ShipmentDtos.CustomerShipmentView;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.domain.ShipmentLine;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.sales.repository.ShipmentRepository;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerAccessPolicy;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What a shopper may follow of an order they own: what is on its way and what they have paid. Both are reached through
 * the order, so another shopper's order is simply "not found". The shopper sees no branch, no lot and no staff note.
 */
@Service
public class CustomerFulfilmentService {

    private final SalesOrderRepository orders;
    private final ShipmentRepository shipments;
    private final PaymentRepository payments;
    private final com.webmall.rewards.Rewards rewards;
    private final ProductLookup products;
    private final CustomerAccessPolicy accessPolicy;

    public CustomerFulfilmentService(SalesOrderRepository orders, ShipmentRepository shipments,
                                     PaymentRepository payments, ProductLookup products,
                                     CustomerAccessPolicy accessPolicy,com.webmall.rewards.Rewards rewards) {
        this.rewards=rewards;
        this.orders = orders;
        this.shipments = shipments;
        this.payments = payments;
        this.products = products;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<CustomerShipmentView> shipmentsOf(Long orderId) {
        SalesOrder order = ownOrder(orderId);
        var found = shipments.findByCompanyIdAndOrderIdOrderByIdAsc(order.getCompanyId(), orderId);
        Set<Long> productIds = found.stream().flatMap(s -> s.getLines().stream()).map(ShipmentLine::getProductId)
                .collect(Collectors.toSet());
        Map<Long, Product> byId = products.byIds(order.getCompanyId(), productIds);
        return found.stream().map(s -> new CustomerShipmentView(s.getId(), s.getReference(), s.getStatus(),
                s.getCarrier(), s.getTrackingNumber(), s.getShippedAt(), s.getDeliveredAt(),
                s.getLines().stream().map(l -> {
                    Product p = byId.get(l.getProductId());
                    return new CustomerShipmentLineView(l.getProductId(), p == null ? null : p.getSku(),
                            p == null ? null : p.getName(), l.getQuantity());
                }).toList())).toList();
    }

    @Transactional(readOnly = true)
    public List<CustomerPaymentView> paymentsOf(Long orderId) {
        SalesOrder order = ownOrder(orderId);
        var refunded=new java.util.HashMap<Long,java.math.BigDecimal>();
        for(var refund:rewards.refunds(orderId))
            refunded.merge(refund.paymentId(),refund.amount(),java.math.BigDecimal::add);
        return payments.findByCompanyIdAndOrderIdOrderByIdAsc(order.getCompanyId(), orderId).stream()
                .map(p -> new CustomerPaymentView(p.getReference(), p.getMethod(), p.getStatus(), p.getAmount(),
                        p.getCurrency(), p.getReceivedAt(), p.getVoidedAt(),
                        refunded.getOrDefault(p.getId(),java.math.BigDecimal.ZERO))).toList();
    }

    private SalesOrder ownOrder(Long orderId) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        return orders.findByIdAndCustomerId(orderId, ctx.customerId())
                .orElseThrow(() -> new NotFoundException("Order", orderId));
    }
}
