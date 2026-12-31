package com.webmall.portal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Helpers shared by the real estate tests: the license grant, categories and a valid property body. */
abstract class PropertyTestSupport extends OrderTestSupport {
    static final String PROPERTIES = BASE + "/me/properties";
    private static final java.util.concurrent.atomic.AtomicInteger SEQUENCE = new java.util.concurrent.atomic.AtomicInteger();

    /** Grants (or reactivates) the Real Estate license of the user's company, as an administrator would. */
    protected void licenseRealEstate(String user) throws Exception {
        long company = companyId(user);
        jdbc.update("""
            update company_license set status='ACTIVE',end_at=null where company_id=? and license_id=(select id from license where code='REALESTATE')
            """, company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code='REALESTATE'
            and not exists (select 1 from company_license where company_id=? and license_id=license.id)
            """, company, company);
    }

    protected long categoryId(String slug) {
        return jdbc.queryForObject("select id from product_category where slug=?", Long.class, slug);
    }

    protected String uniqueReference() { return "P-" + System.nanoTime() + "-" + SEQUENCE.incrementAndGet(); }

    protected String house(String reference, String extra) {
        return "{\"reference\":\"" + reference + "\",\"title\":\"Lakeside house\",\"description\":\"Quiet street\","
                + "\"categoryId\":" + categoryId("property-house") + ",\"transactionType\":\"SALE\",\"price\":450000,"
                + "\"country\":\"CA\",\"city\":\"Montreal\",\"bedrooms\":3,\"bathrooms\":2,\"livingArea\":140,"
                + "\"amenities\":[\"GARAGE\",\"GARDEN\"]" + extra + "}";
    }

    protected long createProperty(String user, String body) throws Exception {
        return json.readTree(mvc.perform(as(post(PROPERTIES), user, body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    protected void act(String user, String path) throws Exception {
        mvc.perform(as(post(PROPERTIES + "/" + path), user, "")).andExpect(status().isOk());
    }

    /** A published house of the owner's company, ready for the marketplace. */
    protected long publishedHouse(String user) throws Exception {
        licenseRealEstate(user);
        long id = createProperty(user, house(uniqueReference(), ""));
        act(user, id + "/publish");
        return id;
    }
}
