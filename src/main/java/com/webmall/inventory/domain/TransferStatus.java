package com.webmall.inventory.domain;

/** IN_TRANSIT: the stock has left the source and is not yet anywhere. RECEIVED: it arrived. CANCELLED: it went back. */
public enum TransferStatus {
    IN_TRANSIT,
    RECEIVED,
    CANCELLED
}
