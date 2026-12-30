package com.webmall.shared.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The smallest amount a currency can change hands in (audit F-09). */
class MinorUnitsTest {
    @Test
    void currenciesKeepTheirOwnNumberOfDecimals() {
        assertThat(MinorUnits.digits("CAD")).isEqualTo(2);
        assertThat(MinorUnits.digits("USD")).isEqualTo(2);
        assertThat(MinorUnits.digits("JPY")).isZero();
        assertThat(MinorUnits.digits("KWD")).isEqualTo(3);
    }

    @Test
    void anUnknownOrPseudoCurrencyFallsBackToTwoAndNothingExceedsTheColumn() {
        assertThat(MinorUnits.digits("ZZZ")).isEqualTo(2);
        assertThat(MinorUnits.digits("XXX")).isEqualTo(2);
        assertThat(MinorUnits.digits(null)).isEqualTo(2);
        assertThat(MinorUnits.digits("CLF")).as("the order columns hold four decimals").isEqualTo(4);
    }

    @Test
    void roundingIsHalfUpAndFlooringNeverGoesAbove() {
        assertThat(MinorUnits.round(new BigDecimal("4.9995"), "CAD")).isEqualByComparingTo("5.00");
        assertThat(MinorUnits.round(new BigDecimal("14.9985"), "CAD")).isEqualByComparingTo("15.00");
        assertThat(MinorUnits.round(new BigDecimal("104.5"), "JPY")).isEqualByComparingTo("105");
        assertThat(MinorUnits.round(new BigDecimal("1.0005"), "KWD")).isEqualByComparingTo("1.001");
        assertThat(MinorUnits.floor(new BigDecimal("2.509"), "CAD")).isEqualByComparingTo("2.50");
        assertThat(MinorUnits.round(new BigDecimal("4.9995"), "CAD").scale()).isEqualTo(2);
    }

    @Test
    void anAmountIsInMinorUnitsWhenItHasNoFinerFraction() {
        assertThat(MinorUnits.isWhole(new BigDecimal("104.99"), "CAD")).isTrue();
        assertThat(MinorUnits.isWhole(new BigDecimal("104.9900"), "CAD")).isTrue();
        assertThat(MinorUnits.isWhole(new BigDecimal("104.9895"), "CAD")).isFalse();
        assertThat(MinorUnits.isWhole(new BigDecimal("105.5"), "JPY")).isFalse();
        assertThat(MinorUnits.isWhole(new BigDecimal("105"), "JPY")).isTrue();
    }

    @Test
    void aSubCentTotalOfAnExistingOrderCanStillBePaidExactly() {
        // Orders placed before this rule can carry four decimals. They keep working at their own precision.
        assertThat(MinorUnits.precision(new BigDecimal("104.9895"), "CAD")).isEqualTo(4);
        assertThat(MinorUnits.precision(new BigDecimal("104.99"), "CAD")).isEqualTo(2);
        assertThat(MinorUnits.precision(new BigDecimal("105"), "JPY")).isZero();
    }
}
