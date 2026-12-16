package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A supporting document (supplier invoice, delivery note ...) kept as a labelled https link. */
@Entity
@Table(name = "reception_document")
@Getter
@Setter
@NoArgsConstructor
public class ReceptionDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reception_id", nullable = false, updatable = false)
    private Reception reception;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 120)
    private String label;

    @Column(nullable = false, length = 500)
    private String url;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "created_by", updatable = false, length = 120)
    private String createdBy;

    public ReceptionDocument(Long merchantId, String label, String url, String createdBy) {
        this.merchantId = merchantId;
        this.label = label;
        this.url = url;
        this.createdBy = createdBy;
    }
}
