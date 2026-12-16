package com.webmall.orders.api;

import com.webmall.orders.domain.PaymentMethod;
import jakarta.validation.constraints.NotNull;

/** How the customer paid. */
public record PaymentRequest(@NotNull PaymentMethod method) {
}
