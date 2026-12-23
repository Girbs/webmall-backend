package com.webmall.sales.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Goods of one order leaving the fulfilment branch. The stock was reserved when the order was placed, so a shipment
 * moves none: it records which order lines, how many units, and with which carrier. An order may ship in several
 * shipments; the service keeps the total shipped of every order line within the quantity ordered.
 */
@Entity
@Table(name = "shipment")
@Getter
@Setter
@NoArgsConstructor
public class Shipment extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;
    @Column(name = "client_reference", length = 60, updatable = false)
    private String clientReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ShipmentStatus status = ShipmentStatus.SHIPPED;

    @Column(length = 80, updatable = false)
    private String carrier;
    @Column(name = "tracking_number", length = 80, updatable = false)
    private String trackingNumber;
    @Column(length = 1000, updatable = false)
    private String notes;

    @Column(name = "shipped_at", nullable = false, updatable = false)
    private Instant shippedAt;
    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @OneToMany(mappedBy = "shipment", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<ShipmentLine> lines = new ArrayList<>();

    public void addLine(ShipmentLine line) {
        line.setShipment(this);
        lines.add(line);
    }
}
