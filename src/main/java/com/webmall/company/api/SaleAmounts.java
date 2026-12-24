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
}
