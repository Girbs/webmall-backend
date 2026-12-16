package com.webmall.orders.api;

import java.math.BigDecimal;
import java.time.Instant;

/** A row of the orders list. */
public record OrderSummary(Long id, String reference, String status, String channel, String fulfilment,
                           String customerName, Long locationId, String locationName, long units, int lineCount,
                           String currency, BigDecimal total, String paymentStatus, Instant createdAt,
                           String createdBy) {
}
