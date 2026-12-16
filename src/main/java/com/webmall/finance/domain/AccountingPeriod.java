package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/** A date range of the books. Nothing may be posted inside a closed period; reopening is a separate, audited act. */
@Entity
@Table(name = "accounting_period")
@Getter
@Setter
@NoArgsConstructor
public class AccountingPeriod extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private PeriodStatus status = PeriodStatus.OPEN;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closed_by", length = 120)
    private String closedBy;

    public AccountingPeriod(Long merchantId, String name, LocalDate startDate, LocalDate endDate) {
        this.merchantId = merchantId;
        this.name = name;
        this.startDate = startDate;
        this.endDate = endDate;
    }

    public enum PeriodStatus {
        OPEN, CLOSED
    }
}
