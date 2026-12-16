package com.webmall.receiving.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A row of the receptions list. The money fields are null for callers who may not see costs. {@code grossProfit},
 * {@code marginPercent} and {@code roiPercent} are projections from planned selling prices, never sales.
 */
public record ReceptionSummary(Long id, String reference, String status, Long supplierId, String supplierName,
                               String purchaseOrderRef, Long locationId, String locationName,
                               LocalDate receptionDate, int lineCount, long expectedUnits, long receivedUnits,
                               long rejectedUnits, long pendingUnits, String currency, BigDecimal landedTotal,
                               BigDecimal grossProfit, BigDecimal marginPercent, BigDecimal roiPercent,
                               boolean projectionComplete, Instant createdAt, String createdBy) {
}
