package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One product received into one branch: the STOCK LOT. Order lines allocate from it, transfers take from it as
 * {@code source_stock} and create a new one as {@code destination_stock}, snapshots reference it and a surplus
 * adjustment creates one. The quantity received never changes after posting; what is still on hand is calculated by
 * the stock ledger (received minus everything that has left the lot), so there is no second stock table to drift.
 */
@Entity
@Table(name = "reception_line")
@Getter
@Setter
@NoArgsConstructor
public class ReceptionLine extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reception_id", nullable = false, updatable = false)
    private Reception reception;

    /** Copied from the reception so the database can prove, by composite keys, that branch and product agree. */
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long productId;

    /** Optional: surplus and transfer lots have no supplier. */
    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "quantity_received", nullable = false, precision = 19, scale = 4)
    private BigDecimal quantityReceived;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitCost;

    @Column(name = "lot_code", length = 60)
    private String lotCode;

    @Column(length=120)
    private String serialKey;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;
}
