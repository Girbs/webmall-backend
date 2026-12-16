package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A real-world place where the merchant keeps money. It owns one asset account in the chart; its balance is never
 * stored: it is the opening balance plus the posted transactions (see FinancialAccountService).
 */
@Entity
@Table(name = "financial_account")
@Getter
@Setter
@NoArgsConstructor
public class FinancialAccount extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, updatable = false, length = 20)
    private AccountType type;

    @Column(length = 120)
    private String institution;

    /** Only a masked reference (for example "****1234"); full account numbers are never stored. */
    @Column(name = "account_ref", length = 40)
    private String accountRef;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "opening_balance", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal openingBalance = BigDecimal.ZERO;

    @Column(name = "opening_date", nullable = false, updatable = false)
    private LocalDate openingDate;

    @Column(name = "location_id")
    private Long locationId;

    @Column(length = 300)
    private String description;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "ledger_account_id", nullable = false, updatable = false)
    private Long ledgerAccountId;

    @Column(name = "last_reconciled_at")
    private LocalDate lastReconciledAt;
}
