package com.webmall.catalog.api;

/**
 * What other modules need to know about a variant. {@code optionLabel} is e.g. "M / Black" (empty if no options).
 * {@code categoryName} is the top-level category and {@code subCategoryName} the product's own, more specific
 * category (null when the product sits directly in a top-level category). {@code unitOfMeasure} is the code
 * (UNIT, BOX, KG ...) the product is counted in.
 */
public record VariantRef(Long variantId, Long productId, String productName, String sku, String optionLabel,
                         boolean variantActive, boolean productArchived, Long categoryId, String categoryName,
                         String subCategoryName, String unitOfMeasure) {
}
