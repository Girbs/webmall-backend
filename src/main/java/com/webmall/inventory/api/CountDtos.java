package com.webmall.inventory.api;

import com.webmall.inventory.domain.AdjustmentKind;
import com.webmall.inventory.domain.CountStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Request and read models of stock counts and of the adjustment that balances them. */
public final class CountDtos {

    private CountDtos() {
    }

    public record SnapshotRequest(@NotNull Long branchId) {}

    public record SnapshotSummary(Long id, Long branchId, Instant takenAt, String createdBy, Long products,
                                  Long lineCount, BigDecimal cost, BigDecimal retail) {}

    public record SnapshotLine(Long id, Long productId, String product, String sku, String unit,
                               Long receptionId, String reception, Long receptionLineId, String lotCode,
                               java.time.LocalDate expiryDate, BigDecimal received, BigDecimal physical,
                               BigDecimal reserved, BigDecimal available, BigDecimal unitCost, BigDecimal price,
                               BigDecimal cost, BigDecimal retail, BigDecimal reservedValue, BigDecimal availableValue) {}

    public record CountLink(Long id, String reference) {}

    public record SnapshotView(Long id, Long branchId, Instant takenAt, String createdBy,
                               CountLink stockCount, List<SnapshotLine> lines) {}

    public record StartCountRequest(@NotNull Long branchId, @Size(max = 1000) String notes) {
    }

    /**
     * One product found on the shelves. {@code surplusUnitCost} is only needed for a product that had no stock in the
     * snapshot, because there is then no cost to take from the existing lots.
     */
    public record CountedItemRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin(value = "0", message = "must not be negative") BigDecimal countedQuantity,
            @DecimalMin(value = "0", message = "must not be negative") BigDecimal surplusUnitCost) {
    }

    public record RecordCountRequest(@NotEmpty @Valid List<CountedItemRequest> items) {
    }

    public record CountItemView(Long id, Long productId, BigDecimal systemQuantity, BigDecimal countedQuantity,
                                BigDecimal difference, BigDecimal surplusUnitCost, BigDecimal unitCost) {
    }

    public record AdjustmentItemView(Long id, Long productId, AdjustmentKind kind, BigDecimal quantity,
                                     BigDecimal unitCost, Long stockCountItemId, Long snapshotLineId, Long sourceStockId, Long surplusStockId) {
    }

    public record AdjustmentView(Long id, String reference, Long branchId, Long stockCountId, Instant adjustedAt, String createdBy,
                                 List<AdjustmentItemView> items) {
    }

    public record CountView(Long id, String reference, Long branchId, CountStatus status, String notes,
                            Long snapshotId, Instant createdAt, String createdBy, Instant snapshotTakenAt, List<CountItemView> items, AdjustmentView adjustment,
                            Instant updatedAt, Long version) {
    }
}
