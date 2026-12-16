package com.webmall.receiving.service;

import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.LineFinancials;
import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.shared.finance.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The financial rules of a reception, as pure functions: no database, no framework, so every formula is unit tested.
 * Everything is BigDecimal at 4 decimals with HALF_UP rounding (see {@link Money}); percentages are plain numbers.
 */
public final class ReceptionCalculator {

    /** {@code receivedQuantity} is only used to find the expenses that belong to units that never arrived. */
    public record LineInput(Long variantId, long quantity, long receivedQuantity, BigDecimal unitPrice,
                            BigDecimal listPrice, BigDecimal taxRate) {
    }

    public record ExpenseInput(BigDecimal amount, AllocationMethod method) {
    }

    private ReceptionCalculator() {
    }

    public static Financials calculate(String currency, boolean pricesIncludeTax, BigDecimal commissionRate,
                                       BigDecimal paymentFeeRate, List<LineInput> lines, List<ExpenseInput> expenses,
                                       boolean closed) {
        int n = lines.size();
        BigDecimal[] purchase = new BigDecimal[n];
        BigDecimal[] allocated = new BigDecimal[n];
        BigDecimal purchaseTotal = Money.zero();
        for (int i = 0; i < n; i++) {
            purchase[i] = lines.get(i).unitPrice() == null ? Money.zero()
                    : Money.times(lines.get(i).unitPrice(), lines.get(i).quantity());
            allocated[i] = Money.zero();
            purchaseTotal = purchaseTotal.add(purchase[i]);
        }
        BigDecimal expensesTotal = Money.zero();
        for (ExpenseInput expense : expenses) {
            BigDecimal[] shares = allocate(expense, lines, purchase);
            for (int i = 0; i < n; i++) {
                allocated[i] = allocated[i].add(shares[i]);
            }
            expensesTotal = expensesTotal.add(Money.round(expense.amount()));
        }
        return summarize(currency, pricesIncludeTax, commissionRate, paymentFeeRate, lines, purchase, allocated,
                purchaseTotal, expensesTotal, closed);
    }

    /**
     * Spreads one expense over the lines. By value (or by quantity). The last line that takes part receives what is
     * left after rounding, so the shares always add up to the exact amount.
     */
    static BigDecimal[] allocate(ExpenseInput expense, List<LineInput> lines, BigDecimal[] purchase) {
        int n = lines.size();
        BigDecimal amount = Money.round(expense.amount());
        BigDecimal[] bases = new BigDecimal[n];
        BigDecimal totalBase = BigDecimal.ZERO;
        boolean byValue = expense.method() == AllocationMethod.VALUE
                && java.util.Arrays.stream(purchase).anyMatch(v -> v.signum() > 0);
        int last = -1;
        for (int i = 0; i < n; i++) {
            bases[i] = byValue ? purchase[i] : BigDecimal.valueOf(lines.get(i).quantity());
            totalBase = totalBase.add(bases[i]);
            if (bases[i].signum() > 0) {
                last = i;
            }
        }
        BigDecimal[] shares = new BigDecimal[n];
        BigDecimal running = Money.zero();
        for (int i = 0; i < n; i++) {
            if (last < 0 || bases[i].signum() == 0) {
                shares[i] = Money.zero();
            } else if (i == last) {
                shares[i] = amount.subtract(running).max(Money.zero());
            } else {
                shares[i] = amount.multiply(bases[i]).divide(totalBase, Money.SCALE, Money.MODE);
            }
            running = running.add(shares[i]);
        }
        return shares;
    }

    private static Financials summarize(String currency, boolean pricesIncludeTax, BigDecimal commissionRate,
                                        BigDecimal paymentFeeRate, List<LineInput> lines, BigDecimal[] purchase,
                                        BigDecimal[] allocated, BigDecimal purchaseTotal, BigDecimal expensesTotal,
                                        boolean closed) {
        List<LineFinancials> rows = new ArrayList<>();
        BigDecimal revenue = Money.zero();
        BigDecimal tax = Money.zero();
        BigDecimal gross = Money.zero();
        BigDecimal commission = Money.zero();
        BigDecimal fees = Money.zero();
        BigDecimal pricedLanded = Money.zero();
        BigDecimal unabsorbed = Money.zero();
        long units = 0;
        boolean complete = true;
        for (int i = 0; i < lines.size(); i++) {
            LineInput line = lines.get(i);
            BigDecimal landed = purchase[i].add(allocated[i]);
            units += line.quantity();
            if (closed && line.quantity() > 0) {
                unabsorbed = unabsorbed.add(allocated[i].multiply(BigDecimal.valueOf(line.quantity()
                        - line.receivedQuantity())).divide(BigDecimal.valueOf(line.quantity()), Money.SCALE,
                        Money.MODE));
            }
            BigDecimal unitLanded = line.unitPrice() == null || line.quantity() == 0 ? null
                    : landed.divide(BigDecimal.valueOf(line.quantity()), Money.SCALE, Money.MODE);
            if (line.listPrice() == null) {
                complete = false;
                rows.add(new LineFinancials(i, line.variantId(), line.quantity(), purchase[i], allocated[i], landed,
                        unitLanded, null, null, null, null, null, null, null, null, null));
                continue;
            }
            BigDecimal net = Money.netPrice(line.listPrice(), line.taxRate(), pricesIncludeTax);
            BigDecimal lineRevenue;
            BigDecimal lineGross;
            if (pricesIncludeTax) {
                lineGross = Money.times(line.listPrice(), line.quantity());
                lineRevenue = Money.times(net, line.quantity());
            } else {
                lineRevenue = Money.times(line.listPrice(), line.quantity());
                lineGross = lineRevenue.add(Money.percentOf(lineRevenue, line.taxRate()));
            }
            BigDecimal lineTax = lineGross.subtract(lineRevenue);
            BigDecimal profit = lineRevenue.subtract(landed);
            BigDecimal lineCommission = Money.percentOf(lineRevenue, commissionRate);
            BigDecimal lineFee = Money.percentOf(lineGross, paymentFeeRate);
            BigDecimal contribution = profit.subtract(lineCommission).subtract(lineFee);
            rows.add(new LineFinancials(i, line.variantId(), line.quantity(), purchase[i], allocated[i], landed,
                    unitLanded, net, lineRevenue, lineTax, profit, lineCommission, lineFee, contribution,
                    Money.percentage(profit, lineRevenue), Money.percentage(contribution, landed)));
            revenue = revenue.add(lineRevenue);
            tax = tax.add(lineTax);
            gross = gross.add(lineGross);
            commission = commission.add(lineCommission);
            fees = fees.add(lineFee);
            pricedLanded = pricedLanded.add(landed);
        }
        BigDecimal landedTotal = purchaseTotal.add(expensesTotal);
        BigDecimal profit = revenue.subtract(pricedLanded);
        BigDecimal contribution = profit.subtract(commission).subtract(fees);
        BigDecimal averageUnit = units == 0 ? null
                : landedTotal.divide(BigDecimal.valueOf(units), Money.SCALE, Money.MODE);
        return new Financials(currency, pricesIncludeTax, complete && !lines.isEmpty(), purchaseTotal, expensesTotal,
                landedTotal, closed ? unabsorbed : null, revenue, tax, gross, profit, commission, fees, contribution,
                Money.percentage(profit, revenue), Money.percentage(contribution, pricedLanded), averageUnit, rows);
    }
}
