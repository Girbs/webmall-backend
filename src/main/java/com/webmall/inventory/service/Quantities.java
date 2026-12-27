package com.webmall.inventory.service;

import com.webmall.catalog.domain.Product;
import com.webmall.shared.exception.BusinessRuleException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The one rule for quantities and costs: four decimals, positive, and whole numbers for countable units. */
public final class Quantities {

    public static final int SCALE = 4;

    private Quantities() {
    }

    /** Rounds to the storage scale and refuses decimals for products counted in whole units (pieces, boxes, ...). */
    public static BigDecimal forProduct(Product product, BigDecimal quantity) {
        BigDecimal scaled = quantity.setScale(SCALE, RoundingMode.HALF_UP);
        if (scaled.signum() <= 0) {
            throw new BusinessRuleException("The quantity of " + product.getSku() + " must be greater than zero");
        }
        if ((product.getUnit().isCountable() || "SERIAL".equals(product.getTracking())) && scaled.stripTrailingZeros().scale() > 0) {
            throw new BusinessRuleException(product.getSku() + " is counted in whole units: the quantity cannot have decimals");
        }
        return scaled;
    }

    public static BigDecimal cost(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** A counted quantity: zero is a valid count ("none left"), negative is not, and countable units stay whole. */
    public static BigDecimal counted(Product product, BigDecimal quantity) {
        BigDecimal scaled = quantity.setScale(SCALE, RoundingMode.HALF_UP);
        if (scaled.signum() < 0) {
            throw new BusinessRuleException("The counted quantity of " + product.getSku() + " cannot be negative");
        }
        if ((product.getUnit().isCountable() || "SERIAL".equals(product.getTracking())) && scaled.stripTrailingZeros().scale() > 0) {
            throw new BusinessRuleException(product.getSku() + " is counted in whole units: the quantity cannot have decimals");
        }
        return scaled;
    }
}
