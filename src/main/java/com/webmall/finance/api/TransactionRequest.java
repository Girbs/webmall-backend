package com.webmall.finance.api;

import com.webmall.finance.domain.TxnReason;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Money In or Money Out on one financial account. The direction follows from the reason; the ledger treatment is
 * decided on the server. {@code idempotencyKey} makes a retried request return the first result instead of a copy.
 */
public record TransactionRequest(
        @NotNull Long accountId,
        LocalDate date,
        @NotNull TxnReason reason,
        @NotNull @DecimalMin("0.01") @DecimalMax("999999999999") BigDecimal amount,
        Long categoryId,
        @Size(max = 300) String description,
        @Size(max = 12) String partyType,
        Long partyId,
        @Size(max = 150) String partyName,
        @Valid List<AllocationRequest> allocations,
        @Size(max = 80) String idempotencyKey) {
}
