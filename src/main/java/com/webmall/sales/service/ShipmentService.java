package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.inventory.service.BranchStockGuard;
import com.webmall.inventory.service.Quantities;
import com.webmall.sales.api.ShipmentDtos.ShipLineRequest;
import com.webmall.sales.api.ShipmentDtos.ShipRequest;
import com.webmall.sales.api.ShipmentDtos.ShipmentLineView;
import com.webmall.sales.api.ShipmentDtos.ShipmentView;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.domain.Shipment;
import com.webmall.sales.domain.ShipmentLine;
import com.webmall.sales.domain.ShipmentStatus;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.sales.repository.ShipmentRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Shipping the goods of an order. The stock was reserved when the order was placed, so a shipment moves none: it
 * records which units left, with which carrier. The order row is locked first, so two shipments of one order can never
 * carry the same unit twice; the total shipped of an order line never exceeds its quantity. Shipping needs
 * SHIPMENT_MANAGE in the branch that fulfils the order. The same {@code clientReference} returns the shipment already made.
 */
@Service
public class ShipmentService {
    private final com.webmall.rewards.Rewards rewards;
    private final OrderActivity activity;

    public record Shipped(ShipmentView shipment, boolean created) {
    }

    private static final String PREFIX = "SHP";

    private final ShipmentRepository shipments;
    private final BranchStockGuard guard;
    private final SalesOrderRepository orders;
    private final ProductLookup products;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public ShipmentService(com.webmall.rewards.Rewards rewards, ShipmentRepository shipments, BranchStockGuard guard, SalesOrderRepository orders, ProductLookup products,
                           DocumentNumbers numbers, AccessPolicy accessPolicy, OrderActivity activity) {
        this.rewards=rewards;
        this.activity=activity;
        this.shipments = shipments;
        this.guard = guard;
        this.orders = orders;
        this.products = products;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<ShipmentView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.SHIPMENT_VIEW);
        List<Shipment> found = scope.all()
                ? shipments.findByCompanyIdOrderByIdDesc(ctx.companyId())
                : shipments.findByCompanyIdAndBranchIdInOrderByIdDesc(ctx.companyId(), scope.branchIds());
        return views(ctx.companyId(), found);
    }

    @Transactional(readOnly = true)
    public ShipmentView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Shipment shipment = shipments.findByIdAndCompanyId(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Shipment", id));
        if (!accessPolicy.branchScope(Permission.SHIPMENT_VIEW).contains(shipment.getBranchId())) {
            throw new ForbiddenException("You do not work in the branch of this shipment");
        }
        return views(ctx.companyId(), List.of(shipment)).get(0);
    }

    /** Confirming a delivery twice is harmless: the second call returns the shipment as it already is. */
    @Transactional
    public ShipmentView deliver(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Shipment shipment = shipments.findForUpdate(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Shipment", id));
        accessPolicy.requireBranchPermission(Permission.SHIPMENT_MANAGE, shipment.getBranchId());
        if (shipment.getStatus() == ShipmentStatus.SHIPPED) {
            var order=orders.findForUpdateOfCompany(shipment.getOrderId(),ctx.companyId()).orElseThrow();
            shipment.setStatus(ShipmentStatus.DELIVERED);
            shipment.setDeliveredAt(Instant.now());
            shipments.saveAndFlush(shipment);
            rewards.qualify(order.getCustomerId());
            if (order.getStage()!=null && order.getStatus()==OrderStatus.SHIPPED &&
                    shipments.findByCompanyIdAndOrderIdOrderByIdAsc(ctx.companyId(),order.getId()).stream()
                            .allMatch(s->s.getStatus()==ShipmentStatus.DELIVERED))
                activity.transition(order,order.getPickupLocation()==null?"DELIVERED":"PICKED_UP",null);
        }
        return views(ctx.companyId(), List.of(shipment)).get(0);
    }

    /**
     * Ships goods of an order, or returns the shipment already made under the same {@code clientReference}. Locks the
     * order, then enters the fulfilment branch like every movement of goods (refused while the branch is being
     * counted). Without {@code lines} everything still waiting ships; with lines, each product is taken from its order
     * lines oldest lot first and must be fully available.
     */
    @Transactional
    public Shipped ship(Long orderId, ShipRequest request) {
        return ship(orderId,request,false);
    }

    void collect(Long orderId) {
        var result=ship(orderId,new ShipRequest("pickup-"+orderId,"Store pickup",null,null,null),true);
        deliver(result.shipment().id());
    }

    private Shipped ship(Long orderId, ShipRequest request,boolean pickup) {
        CompanyContext ctx = CompanyContextHolder.require();
        SalesOrder order = orders.findForUpdateOfCompany(orderId, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Order", orderId));
        accessPolicy.requireBranchPermission(Permission.SHIPMENT_MANAGE, order.getBranchId());
        String clientReference = blankToNull(request.clientReference());
        if (clientReference != null) {
            var earlier = shipments.findByOrderIdAndClientReference(orderId, clientReference);
            if (earlier.isPresent()) {
                return new Shipped(views(ctx.companyId(), List.of(earlier.get())).get(0), false);
            }
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled order cannot be shipped");
        }
        if (order.getStatus() == OrderStatus.SHIPPED) {
            throw new BusinessRuleException("Everything in this order has already shipped");
        }
        OrderActivity.checkTime(order);
        if(order.getStage()!=null && (!List.of("READY","PARTIALLY_SHIPPED").contains(order.getStage())
                || pickup!=(order.getPickupLocation()!=null)))
            throw new BusinessRuleException("Prepare the order and use its selected fulfillment method.");
        guard.enter(order.getCompanyId(), order.getBranchId());

        Map<Long, BigDecimal> shippedBefore = new HashMap<>();
        for (Object[] row : shipments.shippedByOrderLine(orderId)) {
            shippedBefore.put((Long) row[0], (BigDecimal) row[1]);
        }
        Map<Long, BigDecimal> waiting = new HashMap<>();
        for (OrderLine line : order.getLines()) {
            waiting.put(line.getId(), line.getQuantity().subtract(shippedBefore.getOrDefault(line.getId(), BigDecimal.ZERO)));
        }
        Map<Long, BigDecimal> wanted = wantedPerProduct(order, request.lines(), waiting);

        Shipment shipment = new Shipment();
        shipment.setCompanyId(order.getCompanyId());
        shipment.setBranchId(order.getBranchId());
        shipment.setOrderId(orderId);
        shipment.setClientReference(clientReference);
        shipment.setCarrier(blankToNull(request.carrier()));
        shipment.setTrackingNumber(blankToNull(request.trackingNumber()));
        shipment.setNotes(blankToNull(request.notes()));
        shipment.setShippedAt(Instant.now());
        for (Map.Entry<Long, BigDecimal> entry : wanted.entrySet()) {
            BigDecimal remaining = entry.getValue();
            for (OrderLine line : order.getLines()) {
                BigDecimal open = waiting.get(line.getId());
                if (!line.getProductId().equals(entry.getKey()) || open.signum() <= 0 || remaining.signum() == 0) {
                    continue;
                }
                BigDecimal take = open.min(remaining);
                ShipmentLine shipped = new ShipmentLine();
                shipped.setCompanyId(order.getCompanyId());
                shipped.setBranchId(order.getBranchId());
                shipped.setOrderId(orderId);
                shipped.setOrderLineId(line.getId());
                shipped.setProductId(line.getProductId());
                shipped.setQuantity(take);
                shipment.addLine(shipped);
                waiting.put(line.getId(), open.subtract(take));
                remaining = remaining.subtract(take);
            }
            if (remaining.signum() > 0) {
                throw new BusinessRuleException("Only " + entry.getValue().subtract(remaining).stripTrailingZeros()
                        .toPlainString() + " of product " + entry.getKey() + " is still waiting to ship");
            }
        }
        shipment.setReference(numbers.next(order.getCompanyId(), PREFIX));
        boolean allShipped = waiting.values().stream().allMatch(q -> q.signum() == 0);
        order.setStatus(allShipped ? OrderStatus.SHIPPED : OrderStatus.PARTIALLY_SHIPPED);
        if(order.getStage()!=null) {
            activity.deadline(order,null);
            if(!pickup) activity.transition(order,order.getStatus().name(),null);
        }
        orders.saveAndFlush(order);
        return new Shipped(views(ctx.companyId(), List.of(shipments.saveAndFlush(shipment))).get(0), true);
    }


    /** Product id to quantity: what the caller asked for, or everything that still waits when nothing was asked. */
    private Map<Long, BigDecimal> wantedPerProduct(SalesOrder order, List<ShipLineRequest> requested,
                                                   Map<Long, BigDecimal> waiting) {
        Map<Long, BigDecimal> wanted = new TreeMap<>();
        if (requested == null || requested.isEmpty()) {
            for (OrderLine line : order.getLines()) {
                BigDecimal open = waiting.get(line.getId());
                if (open.signum() > 0) {
                    wanted.merge(line.getProductId(), open, BigDecimal::add);
                }
            }
            return wanted;
        }
        Set<Long> inOrder = order.getLines().stream().map(OrderLine::getProductId).collect(Collectors.toSet());
        Map<Long, Product> byId = products.byIds(order.getCompanyId(), new HashSet<>(inOrder));
        for (ShipLineRequest line : requested) {
            Product product = byId.get(line.productId());
            if (product == null || !inOrder.contains(line.productId())) {
                throw new BusinessRuleException("Product " + line.productId() + " is not part of this order");
            }
            wanted.merge(product.getId(), Quantities.forProduct(product, line.quantity()), BigDecimal::add);
        }
        return wanted;
    }

    private List<ShipmentView> views(Long companyId, List<Shipment> found) {
        Set<Long> productIds = found.stream().flatMap(s -> s.getLines().stream()).map(ShipmentLine::getProductId)
                .collect(Collectors.toSet());
        Map<Long, Product> byId = products.byIds(companyId, productIds);
        return found.stream().map(s -> new ShipmentView(s.getId(), s.getReference(), s.getOrderId(), s.getBranchId(),
                s.getStatus(), s.getCarrier(), s.getTrackingNumber(), s.getNotes(), s.getShippedAt(), s.getDeliveredAt(),
                s.getLines().stream().map(l -> {
                    Product p = byId.get(l.getProductId());
                    return new ShipmentLineView(l.getId(), l.getOrderLineId(), l.getProductId(),
                            p == null ? null : p.getSku(), p == null ? null : p.getName(), l.getQuantity());
                }).toList(), s.getVersion())).toList();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

