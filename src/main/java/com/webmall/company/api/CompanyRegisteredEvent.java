package com.webmall.company.api;

import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.MerchantType;

/**
 * Published inside the registration transaction. Listeners in other modules (branch: default branch,
 * identity: owner user) take part in the same transaction, so a company never exists half-created.
 */
public record CompanyRegisteredEvent(Long companyId, String displayName, MerchantType merchantType,
                                      BusinessCategory businessCategory, String country, String email,
                                      String phone, String ownerFullName, String ownerEmail) {
}
