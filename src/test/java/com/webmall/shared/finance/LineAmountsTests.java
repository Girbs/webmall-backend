package com.webmall.shared.finance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Sale line maths with hand-checked numbers. No Spring, no database. */
class LineAmountsTests {

    static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void aTaxExclusivePriceHasTheTaxAddedOnTop() {
        LineAmounts a = LineAmounts.of(d("20.00"), 3, d("10"), false);
        assertThat(a.net()).isEqualByComparingTo("60.00");
        assertThat(a.tax()).isEqualByComparingTo("6.00");
        assertThat(a.total()).isEqualByComparingTo("66.00");
    }

    @Test
    void aTaxInclusivePriceHasTheTaxSplitOutOfIt() {
        // 115.00 for one unit at 15 % is 100.00 + 15.00
        LineAmounts a = LineAmounts.of(d("115.00"), 1, d("15"), true);
        assertThat(a.net()).isEqualByComparingTo("100.00");
        assertThat(a.tax()).isEqualByComparingTo("15.00");
        assertThat(a.total()).isEqualByComparingTo("115.00");
    }

    @Test
    void netPlusTaxAlwaysEqualsTheTotalEvenWhenTheSplitRounds() {
        LineAmounts a = LineAmounts.of(d("9.99"), 3, d("14.975"), true);
        assertThat(a.net().add(a.tax())).isEqualByComparingTo(a.total());
        assertThat(a.total()).isEqualByComparingTo("29.97");
        LineAmounts b = LineAmounts.of(d("9.99"), 3, d("14.975"), false);
        assertThat(b.net().add(b.tax())).isEqualByComparingTo(b.total());
    }

    @Test
    void aZeroRateAddsNothingInEitherMode() {
        assertThat(LineAmounts.of(d("5.00"), 2, BigDecimal.ZERO, true).tax()).isEqualByComparingTo("0");
        assertThat(LineAmounts.of(d("5.00"), 2, null, false).total()).isEqualByComparingTo("10.00");
    }

    @Test
    void sumsAddUpLineByLine() {
        LineAmounts sum = LineAmounts.of(d("10.00"), 1, d("10"), false)
                .plus(LineAmounts.of(d("20.00"), 1, d("10"), false));
        assertThat(sum.net()).isEqualByComparingTo("30.00");
        assertThat(sum.tax()).isEqualByComparingTo("3.00");
        assertThat(sum.total()).isEqualByComparingTo("33.00");
    }
}
