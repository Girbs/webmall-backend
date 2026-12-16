package com.webmall.stock.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A transfer document. DISPATCHED = the units left the source and are in transit; RECEIVED = they arrived;
 * CANCELLED = they went back to the source. An instant transfer is created already RECEIVED.
 */
@Entity
@Table(name = "stock_transfer")
@Getter
@Setter
@NoArgsConstructor
public class StockTransfer extends AuditableEntity {

    public static final String SOURCE = "TRANSFER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    /** What the user typed as reference (carrier waybill, request number ...). */
    @Column(name = "external_ref", length = 80)
    private String externalRef;

    @Column(name = "from_location_id", nullable = false, updatable = false)
    private Long fromLocationId;

    @Column(name = "to_location_id", nullable = false, updatable = false)
    private Long toLocationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private TransferStatus status = TransferStatus.DISPATCHED;

    @Column(length = 500)
    private String note;

    @Column(name = "dispatched_at", nullable = false)
    private Instant dispatchedAt = Instant.now();

    @Column(name = "dispatched_by", length = 120)
    private String dispatchedBy;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "received_by", length = 120)
    private String receivedBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by", length = 120)
    private String cancelledBy;

    @OneToMany(mappedBy = "transfer", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<StockTransferLine> lines = new ArrayList<>();

    public StockTransfer(Long merchantId, String reference, Long fromLocationId, Long toLocationId) {
        this.merchantId = merchantId;
        this.reference = reference;
        this.fromLocationId = fromLocationId;
        this.toLocationId = toLocationId;
    }

    public void addLine(StockTransferLine line) {
        line.setTransfer(this);
        lines.add(line);
    }
}
