package com.webmall.sales.api;

import com.webmall.sales.domain.PaymentMethod;
import com.webmall.sales.domain.PaymentStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/** Request and read models of payments. Nothing here moves money: staff record what the company received. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    /** {@code clientReference} makes a retry harmless: the same key for the same order returns the same payment. */
    public record RecordPaymentRequest(
            @NotNull PaymentMethod method,
            @NotNull @DecimalMin(value = "0.01", message = "must be at least 0.01") BigDecimal amount,
            @Size(max = 500) String note,
            @Size(max = 60) String clientReference) {
    }

    public record CollectionSummary(String currency, long receipts, BigDecimal collected, BigDecimal previous,
                                    long voided, BigDecimal voidedAmount) {
    }

    public record PaymentView(Long id, String reference, Long orderId, Long branchId, PaymentMethod method,
                              PaymentStatus status, BigDecimal amount, String currency, String note,
                              Instant receivedAt, Instant voidedAt, Long version) {
    }

    public record CustomerPaymentView(String reference, PaymentMethod method, PaymentStatus status, BigDecimal amount,
                                      String currency, Instant receivedAt, Instant voidedAt, BigDecimal refunded) {
    }
}
