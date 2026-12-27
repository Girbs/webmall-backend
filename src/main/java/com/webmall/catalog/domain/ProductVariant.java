package com.webmall.catalog.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.math.BigDecimal;

/** Read model for inventory reports. VariantCatalog owns transactional matrix writes. */
@Entity
@Immutable
@Table(name="product_variant")
public class ProductVariant {
    @Id private Long id;
    @Column(name="product_id") private Long productId;
    @Column(precision=19,scale=4) private BigDecimal price;
}
