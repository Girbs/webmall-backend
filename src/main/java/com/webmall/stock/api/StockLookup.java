package com.webmall.stock.api;

import java.util.Collection;
import java.util.Map;

/**
 * Read-only facade other modules (orders, pos, catalog screens ...) use to look at stock. Writing stock
 * (selling, reserving) arrives with those modules and goes through the stock module's own service.
 */
public interface StockLookup {

    /** Units on hand and reserved at one location. Available is on hand minus reserved. */
    record Level(long onHand, long reserved) {
        public long available() {
            return onHand - reserved;
        }
    }

    /** Units on hand of the variant at the location, 0 when nothing was ever received there. */
    long quantityOf(Long merchantId, Long locationId, Long variantId);

    /** On hand and reserved units of the variants at one location. Variants that never had stock there are absent. */
    Map<Long, Level> levelsAt(Long merchantId, Long locationId, Collection<Long> variantIds);

    /** Total units on hand per variant across the given locations. Variants without stock are absent. */
    Map<Long, Long> totalsByVariant(Long merchantId, Collection<Long> locationIds, Collection<Long> variantIds);
}
