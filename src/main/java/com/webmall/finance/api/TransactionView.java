package com.webmall.finance.api;

import com.webmall.finance.domain.FinTransaction;
import com.webmall.finance.domain.PaymentAllocation;
import com.webmall.finance.domain.TxnReason;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record TransactionView(Long id, String reference, LocalDate date, FinTransaction.TxnKind kind,
                              TxnReason reason, FinTransaction.Direction direction, Long accountId,
                              String accountName, BigDecimal amount, String currency, String category,
                              String description, String partyType, Long partyId, String partyName,
                              Long locationId, String transferGroup, FinTransaction.TxnStatus status,
                              Long journalEntryId, boolean reconciled, List<AllocationView> allocations,
                              Instant createdAt, String createdBy) {

    public record AllocationView(PaymentAllocation.Target targetType, Long targetId, String targetReference,
                                 BigDecimal amount) {
    }
}
