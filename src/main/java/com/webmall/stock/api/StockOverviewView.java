package com.webmall.stock.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * One variant at one location, with the whole picture. Quantities: {@code onHand} (physically there),
 * {@code reserved} (promised to orders), {@code available} (on hand minus reserved), {@code pending} (still expected
 * from receptions that were confirmed with the supplier), {@code inTransit} (on its way here from another location).
 * Cumulative counters come from the ledger: {@code received}, {@code sold}, {@code damagedLost} (damaged, lost,
 * expired adjustments) and {@code returned}. {@code status} is EXPECTED (nothing on hand yet, a delivery is
 * awaited), OUT_OF_STOCK, LOW_STOCK or IN_STOCK, the last two judged on available.
 * {@code expectedFrom} lists the receptions the pending units come from. {@code categoryName} is the top-level
 * category, {@code subCategoryName} the product's own. {@code avgUnitCost} and {@code stockValue} are null for
 * callers who may not see costs.
 */
public record StockOverviewView(Long locationId, String locationName, Long variantId, Long productId,
                                String productName, String sku, String optionLabel, String categoryName,
                                String subCategoryName, String unitOfMeasure, long onHand, long reserved,
                                long available, long pending, long inTransit, long received, long sold,
                                long damagedLost, long returned, Long reorderLevel, String status,
                                BigDecimal avgUnitCost, BigDecimal stockValue,
                                List<IncomingStockLookup.Source> expectedFrom) {
}
