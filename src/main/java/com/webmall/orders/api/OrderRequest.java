package com.webmall.orders.api;

import com.webmall.orders.domain.Fulfilment;
import com.webmall.orders.domain.OrderChannel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Creates or replaces the editable content of an order. {@code confirm} true also confirms it (the units are reserved);
 * false keeps it pending. A missing unit price or tax rate falls back to the catalog price and the business default.
 * On update, {@code version} guards against two people editing at once.
 */
public record OrderRequest(
        @NotNull Long locationId,
        OrderChannel channel,
        Fulfilment fulfilment,
        @NotBlank @Size(max = 150) String customerName,
        @Email @Size(max = 254) String customerEmail,
        @Size(max = 40) String customerPhone,
        @Size(max = 300) String deliveryAddress,
        @Size(max = 1000) String notes,
        boolean confirm,
        @NotEmpty @Size(max = 100) @Valid List<Line> lines,
        Long version) {

    public record Line(
            @NotNull Long variantId,
            @NotNull @Min(1) @Max(1_000_000) Long quantity,
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal unitPrice,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal taxRate) {
    }
}
