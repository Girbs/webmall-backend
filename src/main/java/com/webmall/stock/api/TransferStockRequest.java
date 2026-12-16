package com.webmall.stock.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Sends units from one location to another. {@code receiveImmediately} true (or missing, for older clients) moves
 * the stock in one step; false leaves it in transit until the destination confirms the arrival.
 */
public record TransferStockRequest(
        @NotNull Long fromLocationId,
        @NotNull Long toLocationId,
        @Size(max = 80) String reference,
        @Size(max = 500) String note,
        Boolean receiveImmediately,
        @NotEmpty @Size(max = 100) @Valid List<StockLineRequest> lines) {
}

