package com.webmall.stock.api;

import com.webmall.stock.domain.AdjustmentReason;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A manual correction: a positive or negative change (never zero) with a reason. */
public record AdjustStockRequest(
        @NotNull Long locationId,
        @NotNull Long variantId,
        @NotNull @Min(-1_000_000_000) @Max(1_000_000_000) Long quantityChange,
        @NotNull AdjustmentReason reason,
        @Size(max = 500) String note) {
}
