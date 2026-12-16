package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A cost of running the business. Recording it books the expense (Dr expense, Cr Expenses Payable); paying it is a
 * separate Money Out that settles the payable. So an expense recorded today and paid next month hits the profit of
 * today's period and never counts twice.
 */
@Entity
@Table(name = "expense")
@Getter
@Setter
@NoArgsConstructor
public class Expense extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(length = 150)
    private String payee;

    @Column(length = 300)
    private String description;

    /** What the expense costs the business (tax that can be recovered is kept apart in {@code taxAmount}). */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount = BigDecimal.ZERO;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "location_id")
    private Long locationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ExpenseStatus status = ExpenseStatus.UNPAID;

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Recurrence recurring;

    @Column(name = "document_url", length = 500)
    private String documentUrl;

    @Column(length = 500)
    private String notes;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    /** Total owed to the payee: the cost plus the recoverable tax. */
    public BigDecimal total() {
        return amount.add(taxAmount);
    }

    public BigDecimal outstanding() {
        return total().subtract(paidAmount);
    }

    public enum ExpenseStatus { UNPAID, PARTIAL, PAID, VOID }

    public enum Recurrence { WEEKLY, MONTHLY, QUARTERLY, YEARLY }
}
