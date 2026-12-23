package com.webmall.sales.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One order line (a quantity taken from one lot) and how many of its units this shipment carries. */
@Entity
@Table(name = "shipment_line")
@Getter
@Setter
@NoArgsConstructor
public class ShipmentLine extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false, updatable = false)
    private Shipment shipment;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;
    @Column(name = "order_line_id", nullable = false, updatable = false)
    private Long orderLineId;
    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal quantity;
}
