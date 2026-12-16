package com.webmall.receiving.api;

import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.receiving.domain.ExpenseCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Creates or replaces the editable content of a reception. {@code submit} true confirms it with the supplier
 * (status PENDING); false keeps it as a DRAFT. On update, {@code version} guards against two people editing at once.
 * Rates are percentages (15 means 15 %). Missing rates, prices and dates fall back to safe defaults on the server.
 */
public record ReceptionRequest(
        Long supplierId,
        @Size(max = 80) String purchaseOrderRef,
        @NotNull Long locationId,
        LocalDate receptionDate,
        @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal commissionRate,
        @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal paymentFeeRate,
        @Size(max = 1000) String notes,
        boolean submit,
        @NotEmpty @Size(max = 200) @Valid List<Line> lines,
        @Size(max = 30) @Valid List<Expense> expenses,
        @Size(max = 10) @Valid List<Document> documents,
        Long version) {

    public record Line(
            @NotNull Long variantId,
            @NotNull @Min(1) @Max(1_000_000_000) Long expectedQuantity,
            @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal unitPrice,
            @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal listPrice,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal taxRate) {
    }

    public record Expense(
            @NotNull ExpenseCategory category,
            @Size(max = 200) String description,
            @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            AllocationMethod allocationMethod) {
    }

    public record Document(
            @NotBlank @Size(max = 120) String label,
            @NotBlank @Size(max = 500) @Pattern(regexp = "^https://\\S+$", message = "must be an https link") String url) {
    }
}
