package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Comparing what the books say an account holds with what the bank statement says on a date. A difference is shown,
 * never hidden: the merchant records the missing transaction (or a reviewed adjustment) before completing.
 */
@Entity
@Table(name = "reconciliation_session")
@Getter
@Setter
@NoArgsConstructor
public class ReconciliationSession extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "statement_date", nullable = false)
    private LocalDate statementDate;

    @Column(name = "statement_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal statementBalance;

    @Column(name = "recorded_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal recordedBalance;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal difference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ReconStatus status = ReconStatus.DRAFT;

    @Column(length = 300)
    private String note;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "completed_by", length = 120)
    private String completedBy;

    public enum ReconStatus { DRAFT, COMPLETED }
}
