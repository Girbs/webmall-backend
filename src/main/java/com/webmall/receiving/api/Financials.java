package com.webmall.receiving.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * The money side of a reception, always calculated on the server.
 * <pre>
 * landedTotal      = purchaseTotal + expensesTotal                      (what the goods really cost)
 * revenueBeforeTax = quantity x selling price without tax               (tax collected is never revenue)
 * grossProfit      = revenueBeforeTax - landedTotal
 * netContribution  = grossProfit - commission - paymentFees
 * marginPercent    = grossProfit / revenueBeforeTax
 * roiPercent       = netContribution / landedTotal
 * </pre>
 * {@code projectionComplete} is false when some lines have no selling price (their sales are not counted).
 * {@code unabsorbedExpenses} is only set once the reception is closed: the part of the expenses that belonged to
 * units that never entered stock (rejected or not delivered), which is therefore not part of any stock cost.
 */
public record Financials(String currency, boolean pricesIncludeTax, boolean projectionComplete,
                         BigDecimal purchaseTotal, BigDecimal expensesTotal, BigDecimal landedTotal,
                         BigDecimal unabsorbedExpenses, BigDecimal revenueBeforeTax, BigDecimal taxCollected,
                         BigDecimal grossRevenue, BigDecimal grossProfit, BigDecimal commission,
                         BigDecimal paymentFees, BigDecimal netContribution, BigDecimal marginPercent,
                         BigDecimal roiPercent, BigDecimal avgLandedUnitCost, List<LineFinancials> lines) {
}
