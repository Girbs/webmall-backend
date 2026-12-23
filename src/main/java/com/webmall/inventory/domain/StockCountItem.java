package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One product of a count: what the snapshot said the branch held ({@code systemQuantity}) and what people found
 * ({@code countedQuantity}, null until counted). Products that were not counted are left alone by the adjustment.
 */
@Entity
@Table(name = "stock_count_item")
@Getter
@Setter
@NoArgsConstructor
public class StockCountItem extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "stock_count_id", nullable = false, updatable = false)
    private StockCount stockCount;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "system_quantity", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal systemQuantity;

    @Column(name = "counted_quantity", precision = 19, scale = 4)
    private BigDecimal countedQuantity;

    /** Cost given by the counter, used only when the surplus has no stock in the snapshot to take a cost from. */
    @Column(name = "surplus_unit_cost", precision = 19, scale = 4)
    private BigDecimal surplusUnitCost;

    public boolean isCounted() {
        return countedQuantity != null;
    }
}
