package com.webmall.catalog.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** An image of a product, optionally tied to one variant. Registered by https URL (file upload comes later). */
@Entity
@Table(name = "catalog_product_image")
@Getter
@Setter
@NoArgsConstructor
public class ProductImage extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private CatalogProduct product;

    @Column(name = "variant_id")
    private Long variantId;

    @Column(nullable = false, length = 500)
    private String url;

    @Column(name = "alt_text", length = 200)
    private String altText;

    @Column(nullable = false)
    private int position;
}
