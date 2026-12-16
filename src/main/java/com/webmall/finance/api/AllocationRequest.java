package com.webmall.finance.api;

import com.webmall.finance.domain.PaymentAllocation;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** How much of a payment settles a given bill or expense. */
public record AllocationRequest(
        @NotNull PaymentAllocation.Target targetType,
        @NotNull Long targetId,
        @NotNull @DecimalMin("0.01") @DecimalMax("999999999999") BigDecimal amount) {
}
