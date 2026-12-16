package com.webmall.stock.api;

import com.webmall.stock.domain.MovementType;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One line of the stock history. {@code sourceType}/{@code sourceId} point at the document that caused it.
 * {@code unitCost} and {@code valueChange} are null for callers who may not see costs.
 */
public record MovementView(Long id, Instant createdAt, String createdBy, MovementType type, Long locationId,
                           String locationName, Long variantId, String productName, String sku, String optionLabel,
                           long quantityChange, long quantityAfter, String reason, String reference, String note,
                           String batchId, String sourceType, Long sourceId, BigDecimal unitCost,
                           BigDecimal valueChange) {
}

