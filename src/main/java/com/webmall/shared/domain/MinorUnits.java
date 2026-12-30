package com.webmall.shared.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * The smallest amount a currency can change hands in (audit F-09). Money columns hold four decimals, so a currency
 * never reports more than four. An unknown or pseudo currency is treated as having two.
 */
public final class MinorUnits {
    /** Decimals the order and payment columns can hold. */
    public static final int COLUMN = 4;

    private MinorUnits() {
    }

    public static int digits(String currency) {
        if (currency == null) return 2;
        try {
            int digits = Currency.getInstance(currency).getDefaultFractionDigits();
            return digits < 0 ? 2 : Math.min(digits, COLUMN);
        } catch (IllegalArgumentException unknown) {
            return 2;
        }
    }

    /** Rounds half up to the currency's minor unit. */
    public static BigDecimal round(BigDecimal amount, String currency) {
        return amount.setScale(digits(currency), RoundingMode.HALF_UP);
    }

    /** Rounds down, for a limit that an amount must never exceed. */
    public static BigDecimal floor(BigDecimal amount, String currency) {
        return amount.setScale(digits(currency), RoundingMode.DOWN);
    }

    /** True when the amount has no finer fraction than the currency's minor unit. */
    public static boolean isWhole(BigDecimal amount, String currency) {
        return amount.stripTrailingZeros().scale() <= digits(currency);
    }

    /**
     * The decimals an amount tied to this total may use. A total in whole minor units allows minor units. A total
     * placed before this rule, with sub-cent decimals, keeps its own precision so it can still be settled exactly.
     */
    public static int precision(BigDecimal total, String currency) {
        return Math.min(COLUMN, Math.max(digits(currency), total.stripTrailingZeros().scale()));
    }
}
