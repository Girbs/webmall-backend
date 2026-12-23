package com.webmall.catalog.domain;

/** How a product is counted and sold. An attribute of the product, not a separate entity of the approved model. */
public enum UnitOfMeasure {
    UNIT(true), KILOGRAM(false), GRAM(false), LITER(false), MILLILITER(false), METER(false),
    BOX(true), PACK(true), PAIR(true), DOZEN(true);

    private final boolean countable;

    UnitOfMeasure(boolean countable) {
        this.countable = countable;
    }

    /** Countable units (pieces, boxes, ...) can only be received, sold and counted in whole numbers. */
    public boolean isCountable() {
        return countable;
    }
}
