package com.webmall.finance.api;

import com.webmall.finance.domain.AccountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Create or edit a financial account. Type, currency, opening balance and opening date are fixed at creation (the
 * opening balance is already in the books); the other fields can be edited.
 */
public record AccountRequest(
        @NotBlank @Size(max = 120) String name,
        @NotNull AccountType type,
        @Size(max = 120) String institution,
        @Size(max = 40) String accountRef,
        @Size(min = 3, max = 3) String currency,
        @DecimalMin("0") @DecimalMax("999999999999") BigDecimal openingBalance,
        LocalDate openingDate,
        Long locationId,
        @Size(max = 300) String description,
        Boolean active,
        Long version) {
}
