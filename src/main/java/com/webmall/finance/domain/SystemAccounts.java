package com.webmall.finance.domain;

import java.util.List;

/**
 * The default chart of accounts created for every merchant, and the keys posting rules use to find an account.
 * Merchants may rename accounts or add their own; the key stays, so posting never depends on a code or a name.
 */
public final class SystemAccounts {

    public static final String CASH_BANK_DEFAULT = "CASH_DEFAULT";
    public static final String INVENTORY = "INVENTORY";
    public static final String RECEIVABLE = "RECEIVABLE";
    public static final String MARKETPLACE_CLEARING = "MARKETPLACE_CLEARING";
    public static final String RECOVERABLE_TAX = "RECOVERABLE_TAX";
    public static final String PAYABLE = "PAYABLE";
    public static final String EXPENSES_PAYABLE = "EXPENSES_PAYABLE";
    public static final String TAX_PAYABLE = "TAX_PAYABLE";
    public static final String LOANS = "LOANS";
    public static final String OWNER_CAPITAL = "OWNER_CAPITAL";
    public static final String OWNER_DRAWINGS = "OWNER_DRAWINGS";
    public static final String RETAINED_EARNINGS = "RETAINED_EARNINGS";
    public static final String SALES = "SALES";
    public static final String SALES_RETURNS = "SALES_RETURNS";
    public static final String COGS = "COGS";
    public static final String INVENTORY_LOSS = "INVENTORY_LOSS";
    public static final String FIXED_ASSETS = "FIXED_ASSETS";
    public static final String MARKETPLACE_FEES = "MARKETPLACE_FEES";
    public static final String PROCESSING_FEES = "PROCESSING_FEES";
    public static final String BANK_FEES = "BANK_FEES";
    public static final String OTHER_INCOME = "OTHER_INCOME";
    public static final String LOAN_INTEREST = "LOAN_INTEREST";
    public static final String EXCHANGE_DIFFERENCE = "EXCHANGE_DIFFERENCE";
    public static final String SUSPENSE = "SUSPENSE";

    /** Prefix of the key of the expense account that belongs to an expense category. */
    public static final String EXPENSE_PREFIX = "EXP_";
    /** Prefix of the key of the asset account that belongs to a financial account. */
    public static final String FINANCIAL_PREFIX = "FIN_";

    public record Template(String code, String name, AccountClass classification, String key) {
    }

    private static final List<Template> DEFAULTS = List.of(
            new Template("1200", "Inventory", AccountClass.ASSET, INVENTORY),
            new Template("1300", "Accounts Receivable", AccountClass.ASSET, RECEIVABLE),
            new Template("1310", "Marketplace Clearing", AccountClass.ASSET, MARKETPLACE_CLEARING),
            new Template("1400", "Recoverable Taxes", AccountClass.ASSET, RECOVERABLE_TAX),
            new Template("1500", "Fixed Assets", AccountClass.ASSET, FIXED_ASSETS),
            new Template("2100", "Accounts Payable", AccountClass.LIABILITY, PAYABLE),
            new Template("2150", "Expenses Payable", AccountClass.LIABILITY, EXPENSES_PAYABLE),
            new Template("2200", "Taxes Payable", AccountClass.LIABILITY, TAX_PAYABLE),
            new Template("2300", "Loans", AccountClass.LIABILITY, LOANS),
            new Template("3100", "Owner Capital", AccountClass.EQUITY, OWNER_CAPITAL),
            new Template("3200", "Owner Drawings", AccountClass.EQUITY, OWNER_DRAWINGS),
            new Template("3900", "Retained Earnings", AccountClass.EQUITY, RETAINED_EARNINGS),
            new Template("4000", "Sales Revenue", AccountClass.REVENUE, SALES),
            new Template("4900", "Sales Returns", AccountClass.REVENUE, SALES_RETURNS),
            new Template("5000", "Cost of Goods Sold", AccountClass.COGS, COGS),
            new Template("5900", "Inventory Losses and Write-offs", AccountClass.COGS, INVENTORY_LOSS),
            new Template("6500", "Marketplace Fees", AccountClass.EXPENSE, MARKETPLACE_FEES),
            new Template("6510", "Payment Processing Fees", AccountClass.EXPENSE, PROCESSING_FEES),
            new Template("6520", "Bank & Processing Fees", AccountClass.EXPENSE, BANK_FEES),
            new Template("7000", "Other Income", AccountClass.OTHER, OTHER_INCOME),
            new Template("7100", "Loan Interest", AccountClass.OTHER, LOAN_INTEREST),
            new Template("7200", "Exchange Gains and Losses", AccountClass.OTHER, EXCHANGE_DIFFERENCE),
            new Template("7900", "Unclassified (to review)", AccountClass.OTHER, SUSPENSE));

    /** The default expense categories; each gets its own 6xxx ledger account. */
    private static final List<String> EXPENSE_CATEGORIES = List.of(
            "Rent & Occupancy", "Utilities", "Salaries & Wages", "Transportation", "Marketing & Advertising",
            "Professional Services", "Office Supplies", "Maintenance & Repairs", "Insurance",
            "Other Operating Expenses");

    private SystemAccounts() {
    }

    public static List<Template> defaults() {
        return DEFAULTS;
    }

    public static List<String> expenseCategories() {
        return EXPENSE_CATEGORIES;
    }
}
