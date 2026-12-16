package com.webmall.stock.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** Current quantity of one variant at one location. Changed only through StockOperations, under a row lock. */
@Entity
@Table(name = "stock_level")
@Getter
@Setter
@NoArgsConstructor
public class StockLevel extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private Long locationId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(nullable = false)
    private long quantity;

    /** Units promised to orders but still on the shelf. Never more than {@link #quantity}. */
    @Column(name = "reserved_quantity", nullable = false)
    private long reservedQuantity;

    /** Weighted average cost of the units on hand (merchant currency). Kept at the last value when stock hits zero. */
    @Column(name = "avg_unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal avgUnitCost = BigDecimal.ZERO.setScale(4);

    /** At or below this quantity the item counts as low stock. Null = no alert level set. */
    @Column(name = "reorder_level")
    private Long reorderLevel;

    public StockLevel(Long merchantId, Long locationId, Long variantId) {
        this.merchantId = merchantId;
        this.locationId = locationId;
        this.variantId = variantId;
    }

    /** Units that can still be promised or sold: on hand minus reserved. */
    public long getAvailableQuantity() {
        return quantity - reservedQuantity;
    }

    /** Value of the units on hand at the average cost. */
    public BigDecimal getStockValue() {
        return avgUnitCost.multiply(BigDecimal.valueOf(quantity)).setScale(4, java.math.RoundingMode.HALF_UP);
    }
}
