package com.webmall.company.api;

/**
 * Read-only facade other modules use to read a company's business settings (currency, tax mode and rate), so they
 * depend on this interface and not on the company module's services or entities.
 */
public interface CompanyLookup {

    Long storefrontId(String slug);

    CompanyView getView(Long companyId);
}
