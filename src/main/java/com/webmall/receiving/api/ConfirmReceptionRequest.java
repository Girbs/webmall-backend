package com.webmall.receiving.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * One delivery that arrived (the whole order or a part of it). {@code idempotencyKey} is chosen by the client once per
 * delivery: sending the same key again returns the first result and never counts the goods twice (double click,
 * lost response, retry). {@code rejectedQuantity} units were refused at the dock and never enter stock.
 */
public record ConfirmReceptionRequest(
        @NotBlank @Size(max = 64) String idempotencyKey,
        @Size(max = 500) String note,
        @NotEmpty @Size(max = 200) @Valid List<Line> lines) {

    public record Line(
            @NotNull Long lineId,
            @NotNull @Min(0) @Max(1_000_000_000) Long receivedQuantity,
            @Min(0) @Max(1_000_000_000) Long rejectedQuantity) {
    }
}
