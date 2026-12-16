package com.webmall.orders.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A customer order for goods, fulfilled from one location. The merchant's currency and tax mode are copied onto it when
 * it is created, so its figures never change afterwards. Stock only moves through the stock module: the units are
 * reserved when the order is confirmed and leave stock when it is completed. Named SalesOrder because the legacy
 * ReceivingOrder classes already use the word "order".
 */
@Entity
@Table(name = "sales_order")
@Getter
@Setter
@NoArgsConstructor
public class SalesOrder extends AuditableEntity {

    /** Source type written on the stock reservations and movements of an order. */
    public static final String SOURCE = "ORDER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "location_id", nullable = false)
    private Long locationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private OrderStatus status = OrderStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private OrderChannel channel = OrderChannel.ONLINE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Fulfilment fulfilment = Fulfilment.PICKUP;

    @Column(name = "customer_name", nullable = false, length = 150)
    private String customerName;

    @Column(name = "customer_email", length = 254)
    private String customerEmail;

    @Column(name = "customer_phone", length = 40)
    private String customerPhone;

    @Column(name = "delivery_address", length = 300)
    private String deliveryAddress;

    @Column(length = 1000)
    private String notes;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "prices_include_tax", nullable = false, updatable = false)
    private boolean pricesIncludeTax;

    @Column(name = "subtotal_net", nullable = false, precision = 19, scale = 4)
    private BigDecimal subtotalNet = BigDecimal.ZERO;

    @Column(name = "tax_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxTotal = BigDecimal.ZERO;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal total = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 10)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 10)
    private PaymentMethod paymentMethod;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "packed_at")
    private Instant packedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by", length = 120)
    private String cancelledBy;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    @Column(name = "refunded_by", length = 120)
    private String refundedBy;

    @Column(name = "refund_reason", length = 300)
    private String refundReason;

    /** True when the refunded units were put back on the shelf. */
    @Column(nullable = false)
    private boolean restocked;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC, id ASC")
    @BatchSize(size = 50)
    private List<SalesOrderLine> lines = new ArrayList<>();

    public SalesOrder(Long merchantId, String reference, Long locationId) {
        this.merchantId = merchantId;
        this.reference = reference;
        this.locationId = locationId;
    }

    public void addLine(SalesOrderLine line) {
        line.setOrder(this);
        lines.add(line);
    }

    public long units() {
        return lines.stream().mapToLong(SalesOrderLine::getQuantity).sum();
    }
}
