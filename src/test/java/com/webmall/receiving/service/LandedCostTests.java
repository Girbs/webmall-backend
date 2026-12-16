package com.webmall.receiving.service;

import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.LineFinancials;
import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.receiving.service.ReceptionCalculator.ExpenseInput;
import com.webmall.receiving.service.ReceptionCalculator.LineInput;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Landed cost and expense allocation, with hand-checked numbers. No Spring, no database. */
class LandedCostTests {

    static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    static LineInput line(long variant, long quantity, String price, String list, String tax) {
        return new LineInput(variant, quantity, 0, d(price), list == null ? null : d(list), d(tax));
    }

    static Financials calc(boolean includeTax, String commission, String fee, List<LineInput> lines,
                           List<ExpenseInput> expenses) {
        return ReceptionCalculator.calculate("CAD", includeTax, d(commission), d(fee), lines, expenses, false);
    }

    @Test
    void landedCostAddsTheExpensesToThePurchaseAndSpreadsThemByValue() {
        Financials f = calc(false, "0", "0", List.of(line(1, 10, "5.00", null, "0"), line(2, 10, "15.00", null, "0")),
                List.of(new ExpenseInput(d("40.00"), AllocationMethod.VALUE)));

        assertThat(f.purchaseTotal()).isEqualByComparingTo("200.00");
        assertThat(f.expensesTotal()).isEqualByComparingTo("40.00");
        assertThat(f.landedTotal()).isEqualByComparingTo("240.00");
        // value 50 : 150 -> the expense splits 10 : 30
        assertThat(f.lines().get(0).allocatedExpenses()).isEqualByComparingTo("10.00");
        assertThat(f.lines().get(1).allocatedExpenses()).isEqualByComparingTo("30.00");
        assertThat(f.lines().get(0).unitLandedCost()).isEqualByComparingTo("6.00");
        assertThat(f.lines().get(1).unitLandedCost()).isEqualByComparingTo("18.00");
        assertThat(f.avgLandedUnitCost()).isEqualByComparingTo("12.00");
    }

    @Test
    void anExpenseCanBeSpreadByQuantityInstead() {
        Financials f = calc(false, "0", "0", List.of(line(1, 10, "5.00", null, "0"), line(2, 30, "15.00", null, "0")),
                List.of(new ExpenseInput(d("40.00"), AllocationMethod.QUANTITY)));

        assertThat(f.lines().get(0).allocatedExpenses()).isEqualByComparingTo("10.00");
        assertThat(f.lines().get(1).allocatedExpenses()).isEqualByComparingTo("30.00");
    }

    @Test
    void roundingNeverLosesOrInventsMoney() {
        Financials f = calc(false, "0", "0", List.of(line(1, 1, "10.00", null, "0"), line(2, 1, "10.00", null, "0"),
                line(3, 1, "10.00", null, "0")), List.of(new ExpenseInput(d("100.00"), AllocationMethod.VALUE)));

        assertThat(f.lines().get(0).allocatedExpenses()).isEqualByComparingTo("33.3333");
        assertThat(f.lines().get(1).allocatedExpenses()).isEqualByComparingTo("33.3333");
        assertThat(f.lines().get(2).allocatedExpenses()).isEqualByComparingTo("33.3334"); // the last line takes the rest
        BigDecimal shares = f.lines().stream().map(LineFinancials::allocatedExpenses)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(shares).isEqualByComparingTo(f.expensesTotal());
    }

    @Test
    void severalExpensesAddUpAndAZeroValueOrderFallsBackToQuantity() {
        Financials f = calc(false, "0", "0", List.of(line(1, 2, "0.00", null, "0"), line(2, 2, "0.00", null, "0")),
                List.of(new ExpenseInput(d("10.00"), AllocationMethod.VALUE),
                        new ExpenseInput(d("6.00"), AllocationMethod.QUANTITY)));

        assertThat(f.landedTotal()).isEqualByComparingTo("16.00");
        assertThat(f.lines().get(0).allocatedExpenses()).isEqualByComparingTo("8.00");
        assertThat(f.lines().get(1).allocatedExpenses()).isEqualByComparingTo("8.00");
    }

    @Test
    void whenClosedShortTheExpensesOfUndeliveredUnitsAreReportedAsUnabsorbed() {
        // ordered 10 at 5.00 with 20.00 expenses; only 6 arrived and the rest was closed
        Financials f = ReceptionCalculator.calculate("CAD", false, d("0"), d("0"),
                List.of(new LineInput(1L, 10, 6, d("5.00"), null, d("0"))),
                List.of(new ExpenseInput(d("20.00"), AllocationMethod.VALUE)), true);

        assertThat(f.unabsorbedExpenses()).isEqualByComparingTo("8.00"); // 4 of 10 units x 2.00 each
        assertThat(f.landedTotal()).isEqualByComparingTo("70.00");
    }
}
