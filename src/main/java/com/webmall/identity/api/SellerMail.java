package com.webmall.identity.api;

public interface SellerMail {
    void orderPlaced(String recipient, String reference, String amount, long orderId);
}
