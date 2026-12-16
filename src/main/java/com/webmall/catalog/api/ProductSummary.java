package com.webmall.catalog.api;

import com.webmall.catalog.domain.ProductStatus;

import java.math.BigDecimal;
import java.time.Instant;

/** A row of the product list: main image, variant count and the price range instead of every variant. */
public record ProductSummary(Long id, String name, String brand, Long categoryId, String categoryPath,
                             ProductStatus status, int variantCount, BigDecimal minPrice, BigDecimal maxPrice,
                             String imageUrl, Instant updatedAt) {
}
