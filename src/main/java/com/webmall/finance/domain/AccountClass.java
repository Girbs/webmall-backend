package com.webmall.finance.domain;

/**
 * Classification of a ledger account. The code ranges follow the usual chart: 1xxx assets, 2xxx liabilities,
 * 3xxx equity, 4xxx revenue, 5xxx cost of goods sold, 6xxx operating expenses, 7xxx other income and expenses.
 * Assets, cost and expenses grow with debits; liabilities, equity and revenue grow with credits.
 */
public enum AccountClass {
    ASSET(true, '1'), LIABILITY(false, '2'), EQUITY(false, '3'), REVENUE(false, '4'), COGS(true, '5'),
    EXPENSE(true, '6'), OTHER(false, '7');

    private final boolean debitNormal;
    private final char codePrefix;

    AccountClass(boolean debitNormal, char codePrefix) {
        this.debitNormal = debitNormal;
        this.codePrefix = codePrefix;
    }

    public boolean isDebitNormal() {
        return debitNormal;
    }

    /** First digit a code of this class must start with. */
    public char codePrefix() {
        return codePrefix;
    }
}
