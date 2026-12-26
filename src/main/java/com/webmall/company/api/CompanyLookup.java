package com.webmall.company.api;

/**
 * Read-only facade other modules use to read a company's business settings (currency, tax mode and rate), so they
 * depend on this interface and not on the company module's services or entities.
 */
public interface CompanyLookup {

    // A custom slug and branding belong to the published storefront. Online listings
    // also need a stable seller route before the merchant has published a custom page.
    String ONLINE_SELLER = "c.status='ACTIVE' and c.sells_online";
    String SELLER_KEY = "(case when c.storefront_published and c.storefront_slug is not null "
            + "then c.storefront_slug else concat('~',c.id) end)";

    Long storefrontId(String slug);

    CompanyView getView(Long companyId);
}
