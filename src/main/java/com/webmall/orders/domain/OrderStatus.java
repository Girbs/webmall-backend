package com.webmall.orders.domain;

/**
 * Where an order is in its life. PENDING: taken but nothing promised yet (still editable). CONFIRMED: the units are
 * reserved. PACKED: ready to hand over. COMPLETED: handed over, the units left stock. CANCELLED and REFUNDED end it.
 */
public enum OrderStatus {
    PENDING, CONFIRMED, PACKED, COMPLETED, CANCELLED, REFUNDED;

    /** The order reserves stock: units are promised to it and not available to anyone else. */
    public boolean holdsStock() {
        return this == CONFIRMED || this == PACKED;
    }

    /** Not finished yet: it can still be cancelled. */
    public boolean isOpen() {
        return this == PENDING || this == CONFIRMED || this == PACKED;
    }
}
