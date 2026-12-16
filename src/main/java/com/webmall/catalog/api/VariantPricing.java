package com.webmall.catalog.api;

import java.math.BigDecimal;

/** Selling price and declared cost of a variant, for modules that value stock. Cost is null when never entered. */
public record VariantPricing(Long variantId, BigDecimal price, BigDecimal costPrice) {
}
