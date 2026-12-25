package com.webmall.company.api;

import java.util.Optional;

public interface OwnerAccessProvider {
    Optional<CompanyRegistrationView> existing(String account, String contact, String email, Long replaceVersion);
    CompanyRegistrationView provision(Long companyId, String email, String account, String contact);
    CompanyRegistrationView status(String account, String contact);
    void revoke(String account, String contact, long version);
}
