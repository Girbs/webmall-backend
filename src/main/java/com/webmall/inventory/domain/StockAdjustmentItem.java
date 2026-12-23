package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One correction. A DEFICIT takes {@code quantity} out of a lot the snapshot recorded ({@code snapshotLineId} /
 * {@code sourceStockId}); a SURPLUS points at the new lot it created ({@code surplusStockId}, a reception line with
 * source ADJUSTMENT). The database enforces that exactly the fields of the kind are filled.
 */
@Entity
@Table(name = "stock_adjustment_item")
@Getter
@Setter
@NoArgsConstructor
public class StockAdjustmentItem extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "adjustment_id", nullable = false, updatable = false)
    private StockAdjustment adjustment;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "stock_count_item_id", nullable = false, updatable = false)
    private Long stockCountItemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private AdjustmentKind kind;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal unitCost;

    @Column(name = "snapshot_line_id", updatable = false)
    private Long snapshotLineId;

    @Column(name = "source_stock_id", updatable = false)
    private Long sourceStockId;

    @Column(name = "surplus_stock_id")
    private Long surplusStockId;
}
