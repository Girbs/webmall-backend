package com.webmall.stock.domain;

public enum MovementType {
    /** Goods received into a location (supplier delivery, production, return from a customer ...). */
    RECEIPT,
    /** Manual correction with a reason (damaged, lost, found ...). */
    ADJUSTMENT,
    /** Leaves the source location of a transfer. Always paired with a TRANSFER_IN of the same batch. */
    TRANSFER_OUT,
    TRANSFER_IN,
    /** The counted quantity replaced the recorded one; the change is the difference. */
    COUNT,
    /** Units leave stock because an order was fulfilled (written by the orders module through the stock api). */
    SALE,
    /** Units come back from a customer and are put back on the shelf. */
    RETURN
}
