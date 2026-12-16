package com.webmall.catalog.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * One variant inside a product save. {@code id} is set for an existing variant (kept, and updated) and null for a
 * new one; existing variants missing from the request are removed. Prices are in the merchant's currency.
 */
public record VariantRequest(
        Long id,
        @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]+", message = "letters, digits, . - and _ only") String sku,
        @Size(max = 80) String option1Value,
        @Size(max = 80) String option2Value,
        @Size(max = 80) String option3Value,
        @NotNull @DecimalMin("0") @Digits(integer = 13, fraction = 4) BigDecimal price,
        @DecimalMin("0") @Digits(integer = 13, fraction = 4) BigDecimal compareAtPrice,
        @DecimalMin("0") @Digits(integer = 13, fraction = 4) BigDecimal costPrice,
        @Size(max = 64) String barcode,
        Boolean active) {
}
