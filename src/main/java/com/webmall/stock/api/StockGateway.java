package com.webmall.stock.api;

import java.util.List;

/**
 * What other modules may DO to stock (the read side is {@link StockLookup}). Receiving posts delivered goods;
 * orders and the point of sale reserve, release, sell and return units. Every method runs in the caller's
 * transaction when there is one, checks the caller's location scope and never leaves stock negative or below the
 * reserved units.
 */
public interface StockGateway {

    /** Goods that physically arrived. Raises the location's weighted average cost. */
    StockOperationResult postGoodsReceipt(GoodsReceiptCommand command);

    /** Promises units to an order: they stay on hand but stop being available. All lines or none. */
    void reserve(Long locationId, String sourceType, Long sourceId, List<StockLineRequest> lines);

    /** Gives back everything still reserved for the order (cancelled or edited). */
    void releaseReservation(String sourceType, Long sourceId);

    /** The order was fulfilled: the reserved units leave stock as SALE movements. */
    void fulfilReservation(String sourceType, Long sourceId, String reference);

    /** A sale with no prior reservation (point of sale): only available units can be sold. */
    void sell(Long locationId, String sourceType, Long sourceId, String reference, List<StockLineRequest> lines);

    /** Units come back from a customer and go back on the shelf. */
    void returnToStock(Long locationId, String sourceType, Long sourceId, String reference,
                       List<StockLineRequest> lines);
}
