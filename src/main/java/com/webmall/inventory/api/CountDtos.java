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
                                BigDecimal difference, BigDecimal surplusUnitCost) {
    }

    public record AdjustmentItemView(Long id, Long productId, AdjustmentKind kind, BigDecimal quantity,
                                     BigDecimal unitCost, Long sourceStockId, Long surplusStockId) {
    }

    public record AdjustmentView(Long id, String reference, Long branchId, Long stockCountId, Instant adjustedAt,
                                 List<AdjustmentItemView> items) {
    }

    public record CountView(Long id, String reference, Long branchId, CountStatus status, String notes,
                            Instant snapshotTakenAt, List<CountItemView> items, AdjustmentView adjustment,
                            Instant updatedAt, Long version) {
    }
}
