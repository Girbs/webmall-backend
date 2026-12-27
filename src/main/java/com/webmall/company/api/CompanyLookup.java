package com.webmall.company.api;

/**
 * Read-only facade other modules use to read a company's business settings (currency, tax mode and rate), so they
 * depend on this interface and not on the company module's services or entities.
 */
public interface CompanyLookup {

    // Publication controls branding, not the address of an eligible online seller.
    String ONLINE_SELLER = "c.status='ACTIVE' and c.sells_online";
    String SELLER_KEY = "c.storefront_slug";

    Long storefrontId(String slug);

    CompanyView getView(Long companyId);
}
