package com.webmall.catalog.api;

import java.math.BigDecimal;

/** {@code costPrice} is null for callers who may not manage the catalog (it is business-sensitive). */
public record VariantView(Long id, String sku, String option1Value, String option2Value, String option3Value,
                          BigDecimal price, BigDecimal compareAtPrice, BigDecimal costPrice, String barcode,
                          boolean active, int position) {
}
