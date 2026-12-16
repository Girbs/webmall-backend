package com.webmall.finance.api;

import com.webmall.finance.domain.AccountType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** {@code balance} is calculated from the books on every read; it is never stored. */
public record AccountView(Long id, String name, AccountType type, String institution, String accountRef,
                          String currency, BigDecimal openingBalance, LocalDate openingDate, Long locationId,
                          String description, boolean active, BigDecimal balance, boolean availableNow,
                          String ledgerAccountCode, LocalDate lastReconciledAt, Instant createdAt,
                          Instant updatedAt, Long version) {
}
