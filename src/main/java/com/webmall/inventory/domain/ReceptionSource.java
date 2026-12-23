package com.webmall.inventory.domain;

/** Where a reception came from. Only PURCHASE receptions are entered by people; the other two are system generated. */
public enum ReceptionSource {
    PURCHASE,
    /** The destination side of a stock transfer. */
    TRANSFER,
    /** A surplus found by a stock count and posted by a stock adjustment. */
    ADJUSTMENT
}
