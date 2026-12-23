package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Stock moving from one branch of the company to another. Dispatching takes the quantities out of the source lots at
 * once; receiving creates new lots at the destination. Nothing about stock is stored here: what left each lot is
 * simply the sum of the lines of the transfers that are not cancelled.
 */
@Entity
@Table(name = "stock_transfer")
@Getter
@Setter
@NoArgsConstructor
public class StockTransfer extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "source_branch_id", nullable = false, updatable = false)
    private Long sourceBranchId;

    @Column(name = "destination_branch_id", nullable = false, updatable = false)
    private Long destinationBranchId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private TransferStatus status = TransferStatus.IN_TRANSIT;

    @Column(name = "dispatched_at", nullable = false, updatable = false)
    private Instant dispatchedAt;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(length = 1000)
    private String notes;

    @OneToMany(mappedBy = "transfer", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<StockTransferLine> lines = new ArrayList<>();

    public void addLine(StockTransferLine line) {
        line.setTransfer(this);
        lines.add(line);
    }
}
