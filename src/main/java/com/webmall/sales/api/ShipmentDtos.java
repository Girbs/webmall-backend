package com.webmall.sales.api;

import com.webmall.sales.domain.ShipmentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Request and read models of shipments. The shopper sees what is on its way, never the lots it came from. */
public final class ShipmentDtos {

    private ShipmentDtos() {
    }

    public record ShipLineRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin(value = "0.0001", message = "must be greater than zero") BigDecimal quantity) {
    }

    /**
     * Leave {@code lines} out (or empty) to ship everything that is still waiting. The caller names products: the
     * system takes them from the order lines oldest lot first. {@code clientReference} makes a retry harmless.
     */
    public record ShipRequest(
            @Size(max = 60) String clientReference,
            @Size(max = 80) String carrier,
            @Size(max = 80) String trackingNumber,
            @Size(max = 1000) String notes,
            @Valid List<ShipLineRequest> lines) {
    }

    public record ShipmentLineView(Long id, Long orderLineId, Long productId, String sku, String name,
                                   BigDecimal quantity) {
    }

    public record ShipmentView(Long id, String reference, Long orderId, Long branchId, ShipmentStatus status,
                               String carrier, String trackingNumber, String notes, Instant shippedAt,
                               Instant deliveredAt, List<ShipmentLineView> lines, Long version) {
    }

    public record CustomerShipmentLineView(Long productId, String sku, String name, BigDecimal quantity) {
    }

    public record CustomerShipmentView(Long id, String reference, ShipmentStatus status, String carrier,
                                       String trackingNumber, Instant shippedAt, Instant deliveredAt,
                                       List<CustomerShipmentLineView> lines) {
    }
}
