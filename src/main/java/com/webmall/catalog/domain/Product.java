package com.webmall.catalog.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Something a company sells. The product belongs to the company and is shared by all its branches: how many units a
 * branch holds is never stored here, it is calculated from the stock lots (see the inventory module).
 */
@Entity
@Table(name = "product")
@Getter
@Setter
@NoArgsConstructor
public class Product extends AuditableEntity {
    private Integer durationMinutes;
    @Column(length=160)
    private String serviceLocation;

    @Column(nullable=false, length=12, updatable=false)
    private String productType = "PHYSICAL";
    @Column(nullable=false, length=12)
    private String pricingModel = "UNIT";
    private boolean bookingRequired;
    private boolean internalService;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Transient private Long parentId;
    @Transient private java.time.Instant catalogUpdatedAt;
    @Column(length=8)
    private String tracking = "NONE";
    private boolean varied;
    private boolean online;
    private boolean inStore = true;
    @Column(length = 1024)
    private String imageUrl;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(nullable = false, length = 60)
    private String sku;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(length = 2000)
    private String description;
    @Column(length = 100)
    private String brand;
    @Column(length = 60)
    private String barcode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private UnitOfMeasure unit = UnitOfMeasure.UNIT;

    @Column(name = "sale_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal salePrice = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }
}
