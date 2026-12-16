package com.webmall.stock.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** A transfer document. Line costs and the total value are null for callers who may not see costs. */
public record TransferView(Long id, String reference, String externalRef, Long fromLocationId, String fromLocationName,
                           Long toLocationId, String toLocationName, String status, String note, Instant dispatchedAt,
                           String dispatchedBy, Instant receivedAt, String receivedBy, Instant cancelledAt,
                           String cancelledBy, long totalUnits, BigDecimal totalValue, List<Line> lines) {

    public record Line(Long variantId, String productName, String sku, String optionLabel, long quantity,
                       BigDecimal unitCost) {
    }
}
