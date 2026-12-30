package com.webmall.company.api;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Company tax convention for catalog price projections and actual order totals. */
public record SaleAmounts(BigDecimal net, BigDecimal tax, BigDecimal total) {
    public static SaleAmounts of(BigDecimal priced, CompanyView company) {
        BigDecimal rate = company.defaultTaxRate().movePointLeft(2);
        if (company.pricesIncludeTax()) {
            BigDecimal tax = priced.subtract(priced.divide(BigDecimal.ONE.add(rate), 8, RoundingMode.HALF_UP))
                    .setScale(4, RoundingMode.HALF_UP);
            return new SaleAmounts(priced.subtract(tax), tax, priced);
        }
        BigDecimal tax = priced.multiply(rate).setScale(4, RoundingMode.HALF_UP);
        return new SaleAmounts(priced, tax, priced.add(tax));
    }

    /** What an order is charged: the price, the tax and the total are each in the currency's minor unit (audit F-09). */
    public static SaleAmounts ofOrder(BigDecimal priced, CompanyView company) {
        return ofOrder(priced, company.pricesIncludeTax(), company.defaultTaxRate(), company.currency());
    }

    public static SaleAmounts ofOrder(BigDecimal priced, boolean pricesIncludeTax, BigDecimal taxRatePercent, String currency) {
        BigDecimal rate = taxRatePercent.movePointLeft(2);
        BigDecimal price = com.webmall.shared.domain.MinorUnits.round(priced, currency);
        if (pricesIncludeTax) {
            BigDecimal tax = com.webmall.shared.domain.MinorUnits.round(
                    price.subtract(price.divide(BigDecimal.ONE.add(rate), 8, RoundingMode.HALF_UP)), currency);
            return new SaleAmounts(price.subtract(tax), tax, price);
        }
        BigDecimal tax = com.webmall.shared.domain.MinorUnits.round(price.multiply(rate), currency);
        return new SaleAmounts(price, tax, price.add(tax));
    }
}
