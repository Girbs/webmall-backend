package com.webmall.company.api;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Order amounts are rounded to the currency's minor unit before they are added (audit F-09). */
class SaleAmountsTest {
    @Test
    void taxAddedOnTopIsRoundedToTheCent() {
        // 99.99 at 5%: tax is 4.9995 unrounded.
        var amounts = SaleAmounts.ofOrder(new BigDecimal("99.99"), false, new BigDecimal("5"), "CAD");
        assertThat(amounts.net()).isEqualByComparingTo("99.99");
        assertThat(amounts.tax()).isEqualByComparingTo("5.00");
        assertThat(amounts.total()).isEqualByComparingTo("104.99");
        assertThat(amounts.total().scale()).isEqualTo(2);
    }

    @Test
    void taxInsideThePriceLeavesTheTotalAtTheRoundedPrice() {
        // 99.9999 including 15% tax: the customer pays 100.00, of which 13.04 is tax.
        var amounts = SaleAmounts.ofOrder(new BigDecimal("99.9999"), true, new BigDecimal("15"), "CAD");
        assertThat(amounts.total()).isEqualByComparingTo("100.00");
        assertThat(amounts.tax()).isEqualByComparingTo("13.04");
        assertThat(amounts.net()).isEqualByComparingTo("86.96");
        assertThat(amounts.net().add(amounts.tax())).isEqualByComparingTo(amounts.total());
    }

    @Test
    void aCurrencyWithoutMinorUnitsHasNoFractions() {
        var amounts = SaleAmounts.ofOrder(new BigDecimal("1000"), false, new BigDecimal("8.25"), "JPY");
        assertThat(amounts.tax()).isEqualByComparingTo("83");
        assertThat(amounts.total()).isEqualByComparingTo("1083");
        assertThat(amounts.total().scale()).isZero();
    }
}
