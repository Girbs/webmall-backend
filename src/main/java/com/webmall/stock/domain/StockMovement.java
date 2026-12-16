package com.webmall.stock.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;

/** One line of the stock history. Append-only: it is @Immutable, so Hibernate never issues an UPDATE for it. */
@Entity
@Immutable
@Table(name = "stock_movement")
@Getter
@NoArgsConstructor
public class StockMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private Long locationId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, updatable = false, length = 20)
    private MovementType type;

    @Column(name = "quantity_change", nullable = false, updatable = false)
    private long quantityChange;

    @Column(name = "quantity_after", nullable = false, updatable = false)
    private long quantityAfter;

    @Column(length = 30, updatable = false)
    private String reason;

    @Column(length = 80, updatable = false)
    private String reference;

    @Column(length = 500, updatable = false)
    private String note;

    /** Groups the lines written by one operation (both sides of a transfer, every line of a receipt ...). */
    @Column(name = "batch_id", nullable = false, updatable = false, length = 36)
    private String batchId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "created_by", length = 120, updatable = false)
    private String createdBy;

    /** The document that caused this line (RECEPTION, TRANSFER, ORDER ...), so every movement can be traced back. */
    @Column(name = "source_type", length = 20, updatable = false)
    private String sourceType;

    @Column(name = "source_id", updatable = false)
    private Long sourceId;

    /** Cost of one unit in this movement: the incoming landed cost, or the average cost for outgoing units. */
    @Column(name = "unit_cost", precision = 19, scale = 4, updatable = false)
    private BigDecimal unitCost;

    /** Signed value of this movement: quantity change x unit cost. */
    @Column(name = "value_change", precision = 19, scale = 4, updatable = false)
    private BigDecimal valueChange;

    public StockMovement(Long merchantId, Long locationId, Long variantId, MovementType type, long quantityChange,
                         long quantityAfter, String reason, String reference, String note, String batchId,
                         String createdBy, String sourceType, Long sourceId, BigDecimal unitCost,
                         BigDecimal valueChange) {
        this.merchantId = merchantId;
        this.locationId = locationId;
        this.variantId = variantId;
        this.type = type;
        this.quantityChange = quantityChange;
        this.quantityAfter = quantityAfter;
        this.reason = reason;
        this.reference = reference;
        this.note = note;
        this.batchId = batchId;
        this.createdBy = createdBy;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.unitCost = unitCost;
        this.valueChange = valueChange;
    }
}
