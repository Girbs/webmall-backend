package com.webmall.stock.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Goods received into one location. {@code reference} is e.g. the supplier delivery or purchase order number. */
public record ReceiveStockRequest(
        @NotNull Long locationId,
        @Size(max = 80) String reference,
        @Size(max = 500) String note,
        @NotEmpty @Size(max = 100) @Valid List<StockLineRequest> lines) {
}
