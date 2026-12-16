package com.webmall.receiving.api;

import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.receiving.domain.ExpenseCategory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A reception with everything on it. {@code costsVisible} is false for callers without the cost permission: then
 * every price, cost, expense and the financial summary is hidden (null or empty), and only quantities remain.
 */
public record ReceptionView(Long id, String reference, String status, Long supplierId, String supplierName,
                            String purchaseOrderRef, Long locationId, String locationName, String locationType,
                            LocalDate receptionDate, String currency, boolean pricesIncludeTax,
                            BigDecimal commissionRate, BigDecimal paymentFeeRate, String notes, boolean closedShort,
                            boolean editable, String receivedBy, Instant firstPostedAt, Instant lastPostedAt,
                            Instant cancelledAt, String cancelledBy, String cancelReason, long expectedUnits,
                            long receivedUnits, long rejectedUnits, long pendingUnits, boolean costsVisible,
                            boolean inInventory, List<Line> lines, List<Expense> expenses,
                            List<ExpenseTotal> expenseTotals, List<Document> documents, List<Posting> postings,
                            List<Event> events, Financials financials, Instant createdAt, String createdBy,
                            Instant updatedAt, Long version) {

    /**
     * One item of the reception. {@code category} is the top-level category and {@code subCategory} the product's own.
     * {@code onHand}, {@code reserved} and {@code available} are what the reception's location holds right now.
     * The money fields (null without the cost permission) are this item's share: its purchase value, the extra costs
     * allocated to it, what it is expected to sell for before tax, the tax on that, and what is left after everything.
     */
    public record Line(Long id, Long variantId, String sku, String productName, String optionLabel,
                       String categoryName, String subCategoryName, String unitOfMeasure, long expectedQuantity,
                       long receivedQuantity, long rejectedQuantity, long pendingQuantity, long onHand, long reserved,
                       long available, BigDecimal unitPrice, BigDecimal listPrice, BigDecimal taxRate,
                       BigDecimal unitLandedCost, BigDecimal purchaseTotal, BigDecimal otherFees,
                       BigDecimal expectedSales, BigDecimal taxAmount, BigDecimal netTotal) {
    }

    public record Expense(Long id, ExpenseCategory category, String description, BigDecimal amount,
                          AllocationMethod allocationMethod) {
    }

    /** All the extra costs of one kind (e.g. every transport cost added together). */
    public record ExpenseTotal(ExpenseCategory category, BigDecimal amount) {
    }

    public record Document(Long id, String label, String url, Instant createdAt, String createdBy) {
    }

    public record Posting(Long id, Instant postedAt, String postedBy, String note, String batchId,
                          List<PostingLine> lines) {
    }

    public record PostingLine(Long lineId, String sku, long receivedQuantity, long rejectedQuantity,
                              BigDecimal unitCost) {
    }

    public record Event(String type, String message, Instant createdAt, String createdBy) {
    }
}
