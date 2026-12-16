package com.webmall.stock.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One variant of a transfer: how many units, and the unit cost they left the source with. */
@Entity
@Table(name = "stock_transfer_line")
@Getter
@Setter
@NoArgsConstructor
public class StockTransferLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transfer_id", nullable = false, updatable = false)
    private StockTransfer transfer;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(nullable = false, updatable = false)
    private long quantity;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitCost = BigDecimal.ZERO;

    public StockTransferLine(Long merchantId, Long variantId, long quantity, BigDecimal unitCost) {
        this.merchantId = merchantId;
        this.variantId = variantId;
        this.quantity = quantity;
        this.unitCost = unitCost;
    }
}
