package com.webmall.stock.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the stock on hand is worth at its weighted average cost, in total and per location. Only callers with the
 * cost permission may ask for it.
 */
public record ValuationView(String currency, long totalItems, long totalUnits, BigDecimal totalValue,
                            List<Place> places) {

    public record Place(Long locationId, String locationName, long items, long units, BigDecimal value) {
    }
}
