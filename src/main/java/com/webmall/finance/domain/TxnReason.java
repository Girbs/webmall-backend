package com.webmall.finance.domain;

/**
 * Why money moved, in merchant language. The accounting treatment (which ledger accounts are touched) is decided on
 * the server from this reason, never by the person entering it. A payment against a bill or an expense uses the
 * matching reason plus an allocation, so it settles a liability instead of creating a second cost.
 * Transfer reasons are written only by the transfer service.
 */
public enum TxnReason {
    // Money In
    CUSTOMER_PAYMENT(true, true), OTHER_INCOME(true, true), OWNER_CONTRIBUTION(true, true),
    LOAN_RECEIVED(true, true), SUPPLIER_REFUND(true, true), MARKETPLACE_PAYOUT(true, true),
    // Money Out
    OPERATING_EXPENSE(false, true), SUPPLIER_PAYMENT(false, true), EXPENSE_PAYMENT(false, true),
    CUSTOMER_REFUND(false, true), OWNER_WITHDRAWAL(false, true), LOAN_REPAYMENT(false, true),
    ASSET_PURCHASE(false, true), BANK_FEES(false, true),
    // Transfers (one leg each way, plus an optional fee)
    TRANSFER_IN(true, false), TRANSFER_OUT(false, false), TRANSFER_FEE(false, false);

    private final boolean moneyIn;
    private final boolean manual;

    TxnReason(boolean moneyIn, boolean manual) {
        this.moneyIn = moneyIn;
        this.manual = manual;
    }

    public boolean isMoneyIn() {
        return moneyIn;
    }

    /** True when a person may enter it as Money In / Money Out (transfers have their own screen). */
    public boolean isManual() {
        return manual;
    }
}
