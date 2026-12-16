package com.webmall.catalog.api;

import com.webmall.catalog.domain.ProductStatus;
import com.webmall.catalog.domain.UnitOfMeasure;

import java.time.Instant;
import java.util.List;

/** Full product with variants and images. */
public record ProductView(Long id, Long categoryId, String categoryPath, String name, String description,
                          String brand, UnitOfMeasure unitOfMeasure, ProductStatus status, String option1Name,
                          String option2Name,
                          String option3Name, List<VariantView> variants, List<ImageView> images,
                          Instant createdAt, Instant updatedAt, Long version) {
}
