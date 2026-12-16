package com.webmall.receiving.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A goods receipt: what was ordered from a supplier, what actually arrived (in one or several deliveries) and what
 * it really cost. Stock only changes when a delivery is posted; the reception itself never touches quantities.
 */
@Entity
@Table(name = "reception")
@Getter
@Setter
@NoArgsConstructor
public class Reception extends AuditableEntity {

    public static final String SOURCE = "RECEPTION";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "purchase_order_ref", length = 80)
    private String purchaseOrderRef;

    @Column(name = "location_id", nullable = false)
    private Long locationId;

    @Column(name = "reception_date", nullable = false)
    private LocalDate receptionDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReceptionStatus status = ReceptionStatus.DRAFT;

    /** Copied from the business settings when the reception is created, so its figures never change afterwards. */
    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "prices_include_tax", nullable = false, updatable = false)
    private boolean pricesIncludeTax;

    @Column(name = "commission_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal commissionRate = BigDecimal.ZERO;

    @Column(name = "payment_fee_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal paymentFeeRate = BigDecimal.ZERO;

    @Column(length = 1000)
    private String notes;

    /** True when the remaining expected units were given up instead of delivered. */
    @Column(name = "closed_short", nullable = false)
    private boolean closedShort;

    @Column(name = "received_by", length = 120)
    private String receivedBy;

    @Column(name = "first_posted_at")
    private Instant firstPostedAt;

    @Column(name = "last_posted_at")
    private Instant lastPostedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by", length = 120)
    private String cancelledBy;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @OneToMany(mappedBy = "reception", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC, id ASC")
    @BatchSize(size = 50)
    private List<ReceptionLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "reception", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC, id ASC")
    @BatchSize(size = 50)
    private List<ReceptionExpense> expenses = new ArrayList<>();

    @OneToMany(mappedBy = "reception", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    @BatchSize(size = 50)
    private List<ReceptionDocument> documents = new ArrayList<>();

    public Reception(Long merchantId, String reference, Long locationId) {
        this.merchantId = merchantId;
        this.reference = reference;
        this.locationId = locationId;
    }

    public void addLine(ReceptionLine line) {
        line.setReception(this);
        lines.add(line);
    }

    public void addExpense(ReceptionExpense expense) {
        expense.setReception(this);
        expenses.add(expense);
    }

    public void addDocument(ReceptionDocument document) {
        document.setReception(this);
        documents.add(document);
    }

    public boolean hasPostings() {
        return firstPostedAt != null;
    }

    public long pendingUnits() {
        return lines.stream().mapToLong(ReceptionLine::pendingQuantity).sum();
    }
}
