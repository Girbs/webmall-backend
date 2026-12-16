package com.webmall.catalog.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A sellable item of one merchant. Up to three named options (e.g. Size, Color) define its variants; a product
 * without options has exactly one variant. The product and its variants are saved together as one aggregate.
 */
@Entity
@Table(name = "catalog_product")
@Getter
@Setter
@NoArgsConstructor
public class CatalogProduct extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 4000)
    private String description;

    @Column(length = 120)
    private String brand;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private ProductStatus status = ProductStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit_of_measure", nullable = false, length = 10)
    private UnitOfMeasure unitOfMeasure = UnitOfMeasure.UNIT;

    @Column(name = "option1_name", length = 40)
    private String option1Name;

    @Column(name = "option2_name", length = 40)
    private String option2Name;

    @Column(name = "option3_name", length = 40)
    private String option3Name;

    /**
     * Set on every save of the product, its variants or its images. It makes the product row dirty, so the
     * optimistic-lock version always advances even when only a child changed.
     */
    @Column(name = "content_changed_at", nullable = false)
    private Instant contentChangedAt = Instant.now();

    public void touch() {
        this.contentChangedAt = Instant.now();
    }

    /** Batch fetching keeps the product list at a few queries per page instead of two per product. */
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC, id ASC")
    @BatchSize(size = 50)
    private List<Variant> variants = new ArrayList<>();

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC, id ASC")
    @BatchSize(size = 50)
    private List<ProductImage> images = new ArrayList<>();

    public int optionCount() {
        if (option3Name != null) {
            return 3;
        }
        return option2Name != null ? 2 : (option1Name != null ? 1 : 0);
    }
}
