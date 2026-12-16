package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/** One entry of a reception's activity history: who did what and when. Append-only. */
@Entity
@Immutable
@Table(name = "reception_event")
@Getter
@NoArgsConstructor
public class ReceptionEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "reception_id", nullable = false, updatable = false)
    private Long receptionId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 20)
    private String eventType;

    @Column(nullable = false, updatable = false, length = 500)
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "created_by", length = 120, updatable = false)
    private String createdBy;

    public ReceptionEvent(Long merchantId, Long receptionId, String eventType, String message, String createdBy) {
        this.merchantId = merchantId;
        this.receptionId = receptionId;
        this.eventType = eventType;
        this.message = message.length() > 500 ? message.substring(0, 497) + "..." : message;
        this.createdBy = createdBy;
    }
}
