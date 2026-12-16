package com.webmall.shared.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money arithmetic used by receiving and valuation. Everything is BigDecimal with 4 decimals and HALF_UP rounding
 * (the scale of the database columns), never floating point. Percentages are plain numbers: 15 means 15 %.
 */
public final class Money {

    public static final int SCALE = 4;
    public static final RoundingMode MODE = RoundingMode.HALF_UP;

    private Money() {
    }

    public static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(SCALE, MODE);
    }

    public static BigDecimal round(BigDecimal value) {
        return value == null ? zero() : value.setScale(SCALE, MODE);
    }

    public static BigDecimal times(BigDecimal unit, long quantity) {
        return round(unit.multiply(BigDecimal.valueOf(quantity)));
    }

    /** {@code base} x {@code ratePercent} / 100, rounded once at the end. */
    public static BigDecimal percentOf(BigDecimal base, BigDecimal ratePercent) {
        return round(base.multiply(ratePercent).movePointLeft(2));
    }

    /**
     * The selling price without tax. A tax-inclusive list price is divided by (1 + rate); a tax-exclusive one is
     * already the net price.
     */
    public static BigDecimal netPrice(BigDecimal listPrice, BigDecimal ratePercent, boolean pricesIncludeTax) {
        if (!pricesIncludeTax || ratePercent.signum() == 0) {
            return round(listPrice);
        }
        return listPrice.divide(BigDecimal.ONE.add(ratePercent.movePointLeft(2)), SCALE, MODE);
    }

    /** {@code numerator} as a percentage of {@code denominator} with 2 decimals, or null when the base is zero. */
    public static BigDecimal percentage(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() == 0) {
            return null;
        }
        return numerator.multiply(BigDecimal.valueOf(100)).divide(denominator, 2, MODE);
    }
}
