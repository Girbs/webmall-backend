package com.webmall.company.api;

/**
 * Read-only facade other modules use to read a company's business settings (currency, tax mode and rate), so they
 * depend on this interface and not on the company module's services or entities.
 */
public interface CompanyLookup {

    // Publication controls branding, not the address of an eligible online seller.
    String COMMERCE = "exists (select 1 from company_feature cf where cf.company_id=c.id and cf.code='COMMERCE')";
    String ONLINE_SELLER = "c.status='ACTIVE' and c.sells_online and " + COMMERCE;
    String DIRECTORY = "c.status='ACTIVE' and ((c.sells_online and " + COMMERCE + ") or "
            + "(c.directory_visible and c.storefront_published and exists (select 1 from company_feature cf where cf.company_id=c.id and cf.code='PRESENCE')))";
    String REQUESTS = "c.storefront_published and c.offers_services and exists(select 1 from company_feature cf "
            + "where cf.company_id=c.id and cf.code in ('SERVICES','ENTERTAINMENT'))";
    default boolean acceptsRequests(long id) { return licensed(id,"SERVICES") || licensed(id,"ENTERTAINMENT"); }
    boolean licensed(long companyId, String feature);
    String SELLER_KEY = "c.storefront_slug";

    Long storefrontId(String slug);

    CompanyView getView(Long companyId);
}
