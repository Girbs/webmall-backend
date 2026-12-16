package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/** What one posting received for one line, and the unit cost it entered stock at (the historical cost). */
@Entity
@Immutable
@Table(name = "reception_posting_line")
@Getter
@NoArgsConstructor
public class ReceptionPostingLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "posting_id", nullable = false, updatable = false)
    private ReceptionPosting posting;

    @Column(name = "line_id", nullable = false, updatable = false)
    private Long lineId;

    @Column(name = "received_quantity", nullable = false, updatable = false)
    private long receivedQuantity;

    @Column(name = "rejected_quantity", nullable = false, updatable = false)
    private long rejectedQuantity;

    @Column(name = "unit_cost", precision = 19, scale = 4, updatable = false)
    private BigDecimal unitCost;

    public ReceptionPostingLine(Long lineId, long receivedQuantity, long rejectedQuantity, BigDecimal unitCost) {
        this.lineId = lineId;
        this.receivedQuantity = receivedQuantity;
        this.rejectedQuantity = rejectedQuantity;
        this.unitCost = unitCost;
    }

    void attachTo(ReceptionPosting posting) {
        this.posting = posting;
    }
}
