package com.webmall.catalog.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One sellable combination of a product's options, with its own SKU and prices (merchant currency). */
@Entity
@Table(name = "catalog_variant")
@Getter
@Setter
@NoArgsConstructor
public class Variant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Repeated from the product so the SKU can be unique per merchant in the database. */
    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private CatalogProduct product;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(name = "option1_value", length = 80)
    private String option1Value;

    @Column(name = "option2_value", length = 80)
    private String option2Value;

    @Column(name = "option3_value", length = 80)
    private String option3Value;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal price;

    @Column(name = "compare_at_price", precision = 19, scale = 4)
    private BigDecimal compareAtPrice;

    @Column(name = "cost_price", precision = 19, scale = 4)
    private BigDecimal costPrice;

    @Column(length = 64)
    private String barcode;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private int position;
}
