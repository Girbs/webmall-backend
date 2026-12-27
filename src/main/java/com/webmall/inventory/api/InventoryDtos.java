package com.webmall.inventory.api;

import com.webmall.inventory.domain.ReceptionSource;
import com.webmall.inventory.domain.ReceptionStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Request and read models of goods receptions and of the calculated stock. */
public final class InventoryDtos {

    private InventoryDtos() {
    }

    public record ReceptionLineRequest(
            @NotNull Long productId,
            Long supplierId,
            @NotNull @DecimalMin(value = "0.0001", message = "must be greater than zero") BigDecimal quantity,
            @NotNull @DecimalMin(value = "0", message = "must not be negative") BigDecimal unitCost,
            @Size(max = 60) String lotCode,
            LocalDate expiryDate) {
    }

    /** {@code branchId} is honoured on create only: a reception never moves to another branch. */
    public record ReceptionRequest(
            @NotNull Long branchId,
            Instant receivedAt,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<ReceptionLineRequest> lines,
            Long version) {
    }

    public record ReceptionLineView(Long id, Long productId, Long supplierId, BigDecimal quantity, BigDecimal unitCost,
                                    String lotCode, LocalDate expiryDate, String sku, String productName, String unit,
                                    BigDecimal salePrice, BigDecimal expectedRevenue, BigDecimal expectedTax,
                                    BigDecimal expectedMargin, Long parentId) {
    }

    public record ReceptionView(Long id, String reference, Long branchId, ReceptionSource sourceType,
                                ReceptionStatus status, Instant receivedAt, String notes,
                                List<ReceptionLineView> lines, BigDecimal totalCost, Instant updatedAt, Long version,
                                BigDecimal expectedRevenue, BigDecimal expectedMargin) {
    }

    /** Stock of one lot: what came in, what is still on hand, and what is already promised or gone. */
    public record LotView(Long lotId, Long receptionId, String receptionReference, Long branchId, Long productId,
                          Long supplierId, String lotCode, LocalDate expiryDate, BigDecimal unitCost,
                          BigDecimal received, BigDecimal onHand, Instant receivedAt, ReceptionSource source,
                          String sku, String productName, String unit, BigDecimal salePrice, BigDecimal reserved,
                          BigDecimal dispatched, BigDecimal transferred, BigDecimal deficit, BigDecimal physicalOnHand,
                          BigDecimal expectedRevenue, Long parentId) {
    }

    /** Stock of one product in one branch, summed over its lots. */
    public record InventorySummary(Long branchId, int positions, long unavailable, BigDecimal physicalValue,
                                   BigDecimal availableValue, BigDecimal expectedRevenue) {
    }

    public record StockView(Long branchId, Long productId, String sku, String productName, BigDecimal onHand,
                            BigDecimal value, String unit, BigDecimal reserved, BigDecimal physicalOnHand,
                            BigDecimal physicalValue, BigDecimal expectedRevenue, Long parentId) {
    }
}
