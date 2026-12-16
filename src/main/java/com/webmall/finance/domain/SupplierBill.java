package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/** What the merchant owes a supplier. Created when goods are received (or by hand) and settled by payments. */
@Entity
@Table(name = "supplier_bill")
@Getter
@Setter
@NoArgsConstructor
public class SupplierBill extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "reception_id", updatable = false)
    private Long receptionId;

    @Column(name = "posting_id", updatable = false)
    private Long postingId;

    @Column(name = "bill_date", nullable = false)
    private LocalDate billDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal total;

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private BillStatus status = BillStatus.OPEN;

    @Column(length = 300)
    private String notes;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    public BigDecimal outstanding() {
        return total.subtract(paidAmount);
    }

    public enum BillStatus { OPEN, PARTIAL, PAID, VOID }
}
