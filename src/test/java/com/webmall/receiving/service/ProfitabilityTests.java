package com.webmall.receiving.service;

import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.LineFinancials;
import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.receiving.service.ReceptionCalculator.ExpenseInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.webmall.receiving.service.LandedCostTests.calc;
import static com.webmall.receiving.service.LandedCostTests.d;
import static com.webmall.receiving.service.LandedCostTests.line;
import static org.assertj.core.api.Assertions.assertThat;

/** Revenue, tax, profit, margin and ROI of a reception projection, with hand-checked numbers. */
class ProfitabilityTests {

    @Test
    void taxInclusivePricesAreSplitIntoRevenueAndTaxCollected() {
        // 10 units cost 6.00, +20.00 transport = 80.00 landed. Customers pay 11.50 each, 15 % tax included.
        Financials f = calc(true, "5", "2", List.of(line(1, 10, "6.00", "11.50", "15")),
                List.of(new ExpenseInput(d("20.00"), AllocationMethod.VALUE)));
        LineFinancials row = f.lines().get(0);

        assertThat(row.netSellingPrice()).isEqualByComparingTo("10.00");
        assertThat(f.revenueBeforeTax()).isEqualByComparingTo("100.00");
        assertThat(f.taxCollected()).isEqualByComparingTo("15.00"); // never counted as revenue
        assertThat(f.grossRevenue()).isEqualByComparingTo("115.00");
        assertThat(f.grossProfit()).isEqualByComparingTo("20.00");   // 100 - 80
        assertThat(f.commission()).isEqualByComparingTo("5.00");     // 5 % of revenue before tax
        assertThat(f.paymentFees()).isEqualByComparingTo("2.30");    // 2 % of what the customer pays
        assertThat(f.netContribution()).isEqualByComparingTo("12.70");
        assertThat(f.marginPercent()).isEqualByComparingTo("20.00"); // 20 / 100
        assertThat(f.roiPercent()).isEqualByComparingTo("15.88");    // 12.70 / 80
        assertThat(f.projectionComplete()).isTrue();
    }

    @Test
    void taxExclusivePricesAddTheTaxOnTop() {
        Financials f = calc(false, "0", "0", List.of(line(1, 10, "6.00", "10.00", "15")), List.of());

        assertThat(f.revenueBeforeTax()).isEqualByComparingTo("100.00");
        assertThat(f.taxCollected()).isEqualByComparingTo("15.00");
        assertThat(f.grossRevenue()).isEqualByComparingTo("115.00");
        assertThat(f.grossProfit()).isEqualByComparingTo("40.00");
    }

    @Test
    void aLossIsReportedAsNegativeProfitAndMargin() {
        Financials f = calc(false, "0", "0", List.of(line(1, 10, "12.00", "10.00", "0")), List.of());

        assertThat(f.grossProfit()).isEqualByComparingTo("-20.00");
        assertThat(f.marginPercent()).isEqualByComparingTo("-20.00");
        assertThat(f.roiPercent()).isEqualByComparingTo("-16.67");
    }

    @Test
    void linesWithoutASellingPriceMakeTheProjectionIncompleteButKeepTheCosts() {
        Financials f = calc(false, "0", "0", List.of(line(1, 10, "6.00", "10.00", "0"), line(2, 5, "4.00", null, "0")),
                List.of());

        assertThat(f.projectionComplete()).isFalse();
        assertThat(f.landedTotal()).isEqualByComparingTo("80.00");
        assertThat(f.revenueBeforeTax()).isEqualByComparingTo("100.00"); // only the priced line
        assertThat(f.grossProfit()).isEqualByComparingTo("40.00");       // against the priced line's own cost (60)
        assertThat(f.lines().get(1).revenueBeforeTax()).isNull();
        assertThat(f.lines().get(1).unitLandedCost()).isEqualByComparingTo("4.00");
    }

    @Test
    void anEmptyOrZeroRevenueSituationDoesNotDivideByZero() {
        Financials empty = calc(false, "0", "0", List.of(), List.of());
        assertThat(empty.marginPercent()).isNull();
        assertThat(empty.projectionComplete()).isFalse();

        Financials free = calc(false, "0", "0", List.of(line(1, 5, "3.00", "0.00", "0")), List.of());
        assertThat(free.marginPercent()).isNull(); // no revenue: a margin is meaningless, not 0 and not an error
    }
}
