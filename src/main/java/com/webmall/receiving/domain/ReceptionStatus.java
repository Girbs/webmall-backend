package com.webmall.receiving.domain;

public enum ReceptionStatus {
    /** Being prepared; nothing is expected yet. Fully editable. */
    DRAFT,
    /** Confirmed with the supplier, goods are on their way. Still editable until the first delivery is posted. */
    PENDING,
    /** Some of the goods arrived and were posted; the rest is still expected. Prices are locked. */
    PARTIALLY_RECEIVED,
    /** Everything expected arrived (or the rest was closed short). */
    RECEIVED,
    CANCELLED;

    /** Goods can be posted against the reception: confirmed with the supplier, and not yet complete. */
    public boolean acceptsGoods() {
        return this == PENDING || this == PARTIALLY_RECEIVED;
    }

    /**
     * The status of the reception decides whether its items exist in Inventory: a draft is only paperwork and a
     * cancelled reception is dead, so neither shows. Confirmed ones show as expected units, and what arrived is stock.
     */
    public boolean showsInInventory() {
        return this == PENDING || this == PARTIALLY_RECEIVED || this == RECEIVED;
    }
}
