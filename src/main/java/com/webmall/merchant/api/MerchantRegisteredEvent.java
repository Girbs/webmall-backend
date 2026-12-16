package com.webmall.merchant.api;

import com.webmall.merchant.domain.BusinessCategory;
import com.webmall.merchant.domain.MerchantType;

/**
 * Published inside the registration transaction. Listeners in other modules (location: default branch,
 * identity: owner user) take part in the same transaction, so a merchant never exists half-created.
 */
public record MerchantRegisteredEvent(Long merchantId, String displayName, MerchantType merchantType,
                                      BusinessCategory businessCategory, String country, String email,
                                      String phone, String ownerFullName, String ownerEmail) {
}
