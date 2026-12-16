package com.webmall.orders.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Refunds a completed order. {@code restock} true puts the returned units back on the shelf. */
public record RefundRequest(@NotBlank @Size(max = 300) String reason, boolean restock) {
}
