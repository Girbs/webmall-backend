package com.webmall.finance.domain;

/**
 * Classification of a ledger account. The code ranges follow the usual chart: 1xxx assets, 2xxx liabilities,
 * 3xxx equity, 4xxx revenue, 5xxx cost of goods sold, 6xxx operating expenses, 7xxx other income and expenses.
 * Assets, cost and expenses grow with debits; liabilities, equity and revenue grow with credits.
 */
public enum AccountClass {
    ASSET(true), LIABILITY(false), EQUITY(false), REVENUE(false), COGS(true), EXPENSE(true), OTHER(false);

    private final boolean debitNormal;

    AccountClass(boolean debitNormal) {
        this.debitNormal = debitNormal;
    }

    public boolean isDebitNormal() {
        return debitNormal;
    }
}
