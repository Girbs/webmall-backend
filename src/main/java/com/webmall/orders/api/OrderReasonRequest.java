package com.webmall.orders.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Why an order was called off. Kept in the activity history. */
public record OrderReasonRequest(@NotBlank @Size(max = 300) String reason) {
}
