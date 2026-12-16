package com.webmall.orders.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * One order in full. {@code actions} says what the caller may do with it right now (status and permission), so the
 * portal never has to guess; the server still checks every step again.
 */
public record OrderView(Long id, String reference, String status, String channel, String fulfilment,
                        String customerName, String customerEmail, String customerPhone, String deliveryAddress,
                        String notes, Long locationId, String locationName, String currency,
                        boolean pricesIncludeTax, BigDecimal subtotalNet, BigDecimal taxTotal, BigDecimal total,
                        String paymentStatus, String paymentMethod, Instant paidAt, Instant confirmedAt,
                        Instant packedAt, Instant completedAt, Instant cancelledAt, String cancelledBy,
                        String cancelReason, Instant refundedAt, String refundedBy, String refundReason,
                        boolean restocked, long units, List<Line> lines, List<Event> events, Actions actions,
                        Instant createdAt, String createdBy, Instant updatedAt, Long version) {

    public record Line(Long id, Long variantId, String sku, String productName, String optionLabel, long quantity,
                       BigDecimal unitPrice, BigDecimal taxRate, BigDecimal lineNet, BigDecimal lineTax,
                       BigDecimal lineTotal) {
    }

    public record Event(String type, String message, Instant createdAt, String createdBy) {
    }

    public record Actions(boolean edit, boolean confirm, boolean pack, boolean complete, boolean cancel,
                          boolean refund, boolean pay) {
    }
}
