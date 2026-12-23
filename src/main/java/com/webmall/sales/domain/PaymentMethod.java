package com.webmall.sales.domain;

/** How the money reached the company. No payment gateway is integrated: staff record what they received. */
public enum PaymentMethod {
    CASH,
    CARD,
    BANK_TRANSFER,
    OTHER
}
