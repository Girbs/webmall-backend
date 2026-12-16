package com.webmall.finance.service;

import com.webmall.finance.domain.SystemAccounts;
import com.webmall.finance.domain.TxnReason;

/**
 * The accounting treatment of each reason money moves: which account sits opposite the bank / cash account.
 * Money In debits the financial account and credits the counter account; Money Out does the opposite.
 * OPERATING_EXPENSE has no fixed counter account: it uses the account of the chosen expense category.
 */
final class TransactionRules {

    private TransactionRules() {
    }

    /** System key of the counter account, or null when it depends on the expense category. */
    static String counterKey(TxnReason reason) {
        return switch (reason) {
            case CUSTOMER_PAYMENT -> SystemAccounts.RECEIVABLE;
            case OTHER_INCOME -> SystemAccounts.OTHER_INCOME;
            case OWNER_CONTRIBUTION -> SystemAccounts.OWNER_CAPITAL;
            case LOAN_RECEIVED, LOAN_REPAYMENT -> SystemAccounts.LOANS;
            case SUPPLIER_REFUND, SUPPLIER_PAYMENT -> SystemAccounts.PAYABLE;
            case MARKETPLACE_PAYOUT -> SystemAccounts.MARKETPLACE_CLEARING;
            case EXPENSE_PAYMENT -> SystemAccounts.EXPENSES_PAYABLE;
            case CUSTOMER_REFUND -> SystemAccounts.SALES_RETURNS;
            case OWNER_WITHDRAWAL -> SystemAccounts.OWNER_DRAWINGS;
            case ASSET_PURCHASE -> SystemAccounts.FIXED_ASSETS;
            case BANK_FEES, TRANSFER_FEE -> SystemAccounts.BANK_FEES;
            case OPERATING_EXPENSE, TRANSFER_IN, TRANSFER_OUT -> null;
        };
    }

    /** A short label for journal descriptions. */
    static String label(TxnReason reason) {
        return reason.name().toLowerCase().replace('_', ' ');
    }
}
