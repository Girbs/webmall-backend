package com.webmall.orders.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One item of an order. SKU, name and option are copied so the order stays readable if the catalog changes. */
@Entity
@Table(name = "sales_order_line")
@Getter
@Setter
@NoArgsConstructor
public class SalesOrderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private SalesOrder order;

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

    @Column(name = "option_label", length = 200)
    private String optionLabel;

    @Column(nullable = false)
    private long quantity;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal taxRate = BigDecimal.ZERO;

    @Column(name = "line_net", nullable = false, precision = 19, scale = 4)
    private BigDecimal lineNet = BigDecimal.ZERO;

    @Column(name = "line_tax", nullable = false, precision = 19, scale = 4)
    private BigDecimal lineTax = BigDecimal.ZERO;

    @Column(name = "line_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal lineTotal = BigDecimal.ZERO;

    public SalesOrderLine(Long merchantId, Long variantId, String sku, String productName, String optionLabel) {
        this.merchantId = merchantId;
        this.variantId = variantId;
        this.sku = sku;
        this.productName = productName;
        this.optionLabel = optionLabel;
    }
}
