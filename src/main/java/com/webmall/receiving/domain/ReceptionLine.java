package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One item of a reception. SKU and product name are copied so the document stays readable if the catalog changes.
 * Prices are null only on quick receipts (goods booked in without prices); then stock uses its own average cost.
 */
@Entity
@Table(name = "reception_line")
@Getter
@Setter
@NoArgsConstructor
public class ReceptionLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reception_id", nullable = false, updatable = false)
    private Reception reception;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(name = "product_name", nullable = false, length = 250)
    private String productName;

    @Column(name = "expected_quantity", nullable = false)
    private long expectedQuantity;

    @Column(name = "received_quantity", nullable = false)
    private long receivedQuantity;

    /** Units that arrived damaged or wrong and were refused at the dock: never stocked, never costed. */
    @Column(name = "rejected_quantity", nullable = false)
    private long rejectedQuantity;

    /** Purchase price of one unit, excluding recoverable tax. */
    @Column(name = "unit_price", precision = 19, scale = 4)
    private BigDecimal unitPrice;

    /** How the quantity is counted (UNIT, BOX, KG ...). Copied from the product, so the document keeps its meaning. */
    @Column(name = "unit_of_measure", nullable = false, length = 10)
    private String unitOfMeasure = "UNIT";

    /** Planned selling price of one unit as the customer sees it (tax included when the business prices include tax). */
    @Column(name = "list_price", precision = 19, scale = 4)
    private BigDecimal listPrice;

    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal taxRate = BigDecimal.ZERO;

    /** Fixed when the first delivery is posted; every later delivery of this line enters stock at the same cost. */
    @Column(name = "unit_landed_cost", precision = 19, scale = 4)
    private BigDecimal unitLandedCost;

    public ReceptionLine(Long merchantId, Long variantId, String sku, String productName) {
        this.merchantId = merchantId;
        this.variantId = variantId;
        this.sku = sku;
        this.productName = productName;
    }

    public long pendingQuantity() {
        return expectedQuantity - receivedQuantity - rejectedQuantity;
    }
}
