package com.webmall.stock.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** A stock count: the quantities actually counted replace the recorded ones; differences are logged. */
public record CountStockRequest(
        @NotNull Long locationId,
        @Size(max = 500) String note,
        @NotEmpty @Size(max = 200) @Valid List<CountLine> lines) {

    public record CountLine(@NotNull Long variantId, @NotNull @Min(0) @Max(1_000_000_000) Long countedQuantity) {
    }
}
