package com.webmall.stock.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** One line of a receipt or transfer: how many units of a variant. */
public record StockLineRequest(
        @NotNull Long variantId,
        @NotNull @Min(1) @Max(1_000_000_000) Long quantity) {
}
