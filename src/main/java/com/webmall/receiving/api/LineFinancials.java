package com.webmall.receiving.api;

import java.math.BigDecimal;

/**
 * Projected figures of one reception line (all in the business currency). "Projected" because selling prices are
 * plans, not sales. {@code unitLandedCost} is what one unit really costs once its share of the expenses is added.
 * Selling fields are null when the line has no planned selling price.
 */
public record LineFinancials(int position, Long variantId, long quantity, BigDecimal purchaseValue,
                             BigDecimal allocatedExpenses, BigDecimal landedTotal, BigDecimal unitLandedCost,
                             BigDecimal netSellingPrice, BigDecimal revenueBeforeTax, BigDecimal taxCollected,
                             BigDecimal grossProfit, BigDecimal commission, BigDecimal paymentFee,
                             BigDecimal netContribution, BigDecimal marginPercent, BigDecimal roiPercent) {
}
