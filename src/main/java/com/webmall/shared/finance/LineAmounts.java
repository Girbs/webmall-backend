package com.webmall.shared.finance;

import java.math.BigDecimal;

/**
 * What one sale line is worth: the amount before tax, the tax and what the customer pays. Shared by orders and the
 * point of sale so both use the same rounding. A tax-inclusive price contains the tax (it is split out of the price);
 * a tax-exclusive price has the tax added on top. Percentages are plain numbers: 15 means 15 %.
 */
public record LineAmounts(BigDecimal net, BigDecimal tax, BigDecimal total) {

    public static LineAmounts zero() {
        return new LineAmounts(Money.zero(), Money.zero(), Money.zero());
    }

    public static LineAmounts of(BigDecimal unitPrice, long quantity, BigDecimal ratePercent,
                                 boolean pricesIncludeTax) {
        BigDecimal rate = ratePercent == null ? BigDecimal.ZERO : ratePercent;
        BigDecimal gross = Money.times(unitPrice, quantity);
        if (pricesIncludeTax) {
            BigDecimal net = Money.netPrice(gross, rate, true);
            return new LineAmounts(net, Money.round(gross.subtract(net)), gross);
        }
        BigDecimal tax = Money.percentOf(gross, rate);
        return new LineAmounts(gross, tax, Money.round(gross.add(tax)));
    }

    public LineAmounts plus(LineAmounts other) {
        return new LineAmounts(Money.round(net.add(other.net)), Money.round(tax.add(other.tax)),
                Money.round(total.add(other.total)));
    }
}
