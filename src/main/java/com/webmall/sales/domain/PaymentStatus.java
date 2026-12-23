package com.webmall.sales.domain;

/** RECEIVED counts towards what the order has been paid. VOIDED stays for history and counts for nothing. */
public enum PaymentStatus {
    RECEIVED,
    VOIDED
}
