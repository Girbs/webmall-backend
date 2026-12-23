package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** The quantity and cost one lot held when the snapshot was taken. */
@Entity
@Table(name = "inventory_snapshot_line")
@Getter
@Setter
@NoArgsConstructor
public class InventorySnapshotLine extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false, updatable = false)
    private InventorySnapshot snapshot;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    /** The lot (reception line) this line records. */
    @Column(name = "reception_line_id", nullable = false, updatable = false)
    private Long receptionLineId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal unitCost;
}
