package com.webmall.finance.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Moves money between two accounts of the merchant. The fee, when there is one, is charged to the source account. */
public record TransferRequest(
        @NotNull Long fromAccountId,
        @NotNull Long toAccountId,
        LocalDate date,
        @NotNull @DecimalMin("0.01") @DecimalMax("999999999999") BigDecimal amount,
        @DecimalMin("0") @DecimalMax("999999999999") BigDecimal fee,
        @Size(max = 300) String description,
        @Size(max = 80) String idempotencyKey) {
}
