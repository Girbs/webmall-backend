package com.webmall.stock.api;

import java.math.BigDecimal;

/**
 * A row of the stock table: one variant at one location. {@code availableQuantity} is on hand minus reserved.
 * {@code lowStock} means available is at or below the reorder level (only when a level is set); {@code outOfStock}
 * means nothing is available. {@code avgUnitCost} and {@code stockValue} are null for callers who may not see costs.
 */
public record StockView(Long locationId, String locationName, Long variantId, Long productId, String productName,
                        String sku, String optionLabel, long quantity, long reservedQuantity, long availableQuantity,
                        Long reorderLevel, boolean lowStock, boolean outOfStock, BigDecimal avgUnitCost,
                        BigDecimal stockValue) {
}

