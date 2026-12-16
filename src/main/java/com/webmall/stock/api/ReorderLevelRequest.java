package com.webmall.stock.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Sets (or clears, with null) the low-stock alert level of one variant at one location. */
public record ReorderLevelRequest(@Min(0) @Max(1_000_000_000) Long reorderLevel) {
}
