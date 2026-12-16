package com.webmall.finance.domain;

/** Where a merchant keeps money. Card and loan liabilities are not cash and are not modelled as these types. */
public enum AccountType {
    BANK, CASH, CASH_REGISTER, PETTY_CASH, MOBILE_WALLET, PAYMENT_PROCESSOR;

    /** Money that is in hand or in the bank right now. A processor balance is only available once paid out. */
    public boolean isImmediatelyAvailable() {
        return this != PAYMENT_PROCESSOR;
    }

    public boolean isCash() {
        return this == CASH || this == CASH_REGISTER || this == PETTY_CASH;
    }
}
