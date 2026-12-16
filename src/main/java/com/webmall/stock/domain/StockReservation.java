package com.webmall.stock.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Units promised to something (an order) that has not left the shelf yet. The level's reserved total is the sum of
 * its ACTIVE reservations; the row is what lets an order release or fulfil exactly what it reserved.
 */
@Entity
@Table(name = "stock_reservation")
@Getter
@Setter
@NoArgsConstructor
public class StockReservation extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private Long locationId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(nullable = false, updatable = false)
    private long quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ReservationStatus status = ReservationStatus.ACTIVE;

    @Column(name = "source_type", nullable = false, updatable = false, length = 20)
    private String sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    public StockReservation(Long merchantId, Long locationId, Long variantId, long quantity, String sourceType,
                            Long sourceId) {
        this.merchantId = merchantId;
        this.locationId = locationId;
        this.variantId = variantId;
        this.quantity = quantity;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
    }
}
