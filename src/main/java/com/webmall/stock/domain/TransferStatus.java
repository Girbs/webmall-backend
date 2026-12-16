package com.webmall.stock.domain;

public enum TransferStatus {
    /** Left the source, not yet at the destination: the units are "in transit". */
    DISPATCHED,
    RECEIVED,
    /** Called off while in transit: the units went back to the source. */
    CANCELLED
}
