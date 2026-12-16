package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One leg of money moving in or out of one financial account. Immutable once posted: a mistake is reversed (which
 * also reverses its journal entry), never edited. A transfer is two legs sharing {@code transferGroup}.
 * {@code amount} is in the account's currency; {@code baseAmount} is the same money in the business currency at the
 * exchange rate of the day, kept so history never changes when rates do.
 */
@Entity
@Table(name = "fin_transaction")
@Getter
@Setter
@NoArgsConstructor
public class FinTransaction extends AuditableEntity {

    public static final String SOURCE = "TRANSACTION";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "txn_date", nullable = false, updatable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 12)
    private TxnKind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private TxnReason reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 3)
    private Direction direction;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "exchange_rate", nullable = false, updatable = false, precision = 19, scale = 8)
    private BigDecimal exchangeRate = BigDecimal.ONE;

    @Column(name = "base_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal baseAmount;

    @Column(length = 80)
    private String category;

    @Column(length = 300)
    private String description;

    @Column(name = "party_type", length = 12, updatable = false)
    private String partyType;

    @Column(name = "party_id", updatable = false)
    private Long partyId;

    @Column(name = "party_name", length = 150, updatable = false)
    private String partyName;

    @Column(name = "location_id", updatable = false)
    private Long locationId;

    @Column(name = "source_type", length = 30, updatable = false)
    private String sourceType;

    @Column(name = "source_id", updatable = false)
    private Long sourceId;

    @Column(name = "transfer_group", length = 36, updatable = false)
    private String transferGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TxnStatus status = TxnStatus.POSTED;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Column(name = "reconciliation_id")
    private Long reconciliationId;

    @Column(name = "idempotency_key", length = 80, updatable = false)
    private String idempotencyKey;

    public enum TxnKind {
        MONEY_IN, MONEY_OUT, TRANSFER;

        public static TxnKind of(TxnReason reason) {
            if (!reason.isManual()) {
                return TRANSFER;
            }
            return reason.isMoneyIn() ? MONEY_IN : MONEY_OUT;
        }
    }

    public enum Direction { IN, OUT }

    public enum TxnStatus { POSTED, REVERSED }
}
