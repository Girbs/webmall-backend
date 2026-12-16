package com.webmall.stock.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Implemented by the receiving module and read by the stock overview, so stock can show what is still expected
 * without depending on receiving (the dependency points from receiving to stock only). Only receptions that
 * were confirmed with the supplier and are not complete count: drafts, cancelled and finished ones expect nothing.
 */
public interface IncomingStockLookup {

    /** One open reception that still expects units of an item. */
    record Source(Long receptionId, String reference, String status, long units) {
    }

    /** Everything still expected of one item at one location, with the receptions it comes from. */
    record Incoming(Long locationId, Long variantId, long units, List<Source> sources) {
    }

    /** Units still expected, keyed by {@link #key(Long, Long)}, only for items with something left to receive. */
    Map<String, Incoming> incoming(Long merchantId, Collection<Long> locationIds);

    static String key(Long locationId, Long variantId) {
        return locationId + ":" + variantId;
    }
}
