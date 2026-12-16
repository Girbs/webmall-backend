package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One confirmation of goods that physically arrived. Immutable: a posting is never edited or deleted. The unique
 * (reception, idempotency key) pair is what stops the same delivery from being posted twice.
 */
@Entity
@Immutable
@Table(name = "reception_posting")
@Getter
@NoArgsConstructor
public class ReceptionPosting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "reception_id", nullable = false, updatable = false)
    private Long receptionId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    /** Groups the stock movements this posting wrote. */
    @Column(name = "batch_id", nullable = false, updatable = false, length = 36)
    private String batchId;

    @Column(length = 500, updatable = false)
    private String note;

    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt = Instant.now();

    @Column(name = "posted_by", length = 120, updatable = false)
    private String postedBy;

    @OneToMany(mappedBy = "posting", cascade = CascadeType.PERSIST)
    @OrderBy("id ASC")
    private List<ReceptionPostingLine> lines = new ArrayList<>();

    public ReceptionPosting(Long merchantId, Long receptionId, String idempotencyKey, String batchId, String note,
                            String postedBy) {
        this.merchantId = merchantId;
        this.receptionId = receptionId;
        this.idempotencyKey = idempotencyKey;
        this.batchId = batchId;
        this.note = note;
        this.postedBy = postedBy;
    }

    public void addLine(ReceptionPostingLine line) {
        line.attachTo(this);
        lines.add(line);
    }
}
