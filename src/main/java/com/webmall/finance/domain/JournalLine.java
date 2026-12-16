package com.webmall.finance.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One side of a journal entry: either a debit or a credit on one ledger account (never both). */
@Entity
@Table(name = "journal_line")
@Getter
@Setter
@NoArgsConstructor
public class JournalLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "entry_id", nullable = false, updatable = false)
    private JournalEntry entry;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false)
    private int position;

    @Column(name = "ledger_account_id", nullable = false, updatable = false)
    private Long ledgerAccountId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal debit = BigDecimal.ZERO;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal credit = BigDecimal.ZERO;

    @Column(name = "location_id", updatable = false)
    private Long locationId;

    @Column(length = 20, updatable = false)
    private String channel;

    @Column(length = 200, updatable = false)
    private String memo;

    public JournalLine(Long merchantId, Long ledgerAccountId, BigDecimal debit, BigDecimal credit) {
        this.merchantId = merchantId;
        this.ledgerAccountId = ledgerAccountId;
        this.debit = debit;
        this.credit = credit;
    }
}
