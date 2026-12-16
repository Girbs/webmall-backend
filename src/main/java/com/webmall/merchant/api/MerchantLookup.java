package com.webmall.merchant.api;

/**
 * Read-only facade other modules use to read a merchant's business settings (currency, tax mode and rate), so they
 * depend on this interface and not on the merchant module's services or entities.
 */
public interface MerchantLookup {

    MerchantView getView(Long merchantId);
}
