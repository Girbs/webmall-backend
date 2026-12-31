package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public real estate discovery: visibility rules, filtering, privacy and isolation from the shopping catalog. */
class PropertyMarketplaceTests extends PropertyTestSupport {
    static final String MARKET = "/webmall/api/v1/marketplace/properties";

    private JsonNode search(String query) throws Exception {
        return json.readTree(mvc.perform(get(MARKET + query)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private boolean listed(String query, long id) throws Exception {
        for (JsonNode item : search(query).get("items")) if (item.get("id").asLong() == id) return true;
        return false;
    }

    @Test
    void onlyPublishedListingsOfLicensedCompaniesAreVisible() throws Exception {
        licenseRealEstate(OWNER);
        long draft = createProperty(OWNER, house(uniqueReference(), ""));
        long live = publishedHouse(OWNER);
        assertThat(listed("?size=60", live)).isTrue();
        assertThat(listed("?size=60", draft)).isFalse();
        mvc.perform(get(MARKET + "/" + draft)).andExpect(status().isNotFound());

        act(OWNER, live + "/unpublish");
        assertThat(listed("?size=60", live)).isFalse();
        act(OWNER, live + "/publish");
        jdbc.update("update property_detail set availability='SOLD' where product_id=?", live);
        mvc.perform(get(MARKET + "/" + live)).andExpect(status().isNotFound());
        jdbc.update("update property_detail set availability='AVAILABLE' where product_id=?", live);
        jdbc.update("update company_license set status='SUSPENDED' where company_id=? and license_id="
                + "(select id from license where code='REALESTATE')", companyId(OWNER));
        mvc.perform(get(MARKET + "/" + live)).andExpect(status().isNotFound());
    }

    @Test
    void searchFiltersByTypeLocationPriceAndRooms() throws Exception {
        licenseRealEstate(OWNER);
        String city = "Testville" + System.nanoTime();
        long house = createProperty(OWNER, house(uniqueReference(), "").replace("Montreal", city));
        act(OWNER, house + "/publish");
        long rental = createProperty(OWNER, house(uniqueReference(), ",\"rentPeriod\":\"MONTH\"")
                .replace("\"SALE\"", "\"RENT\"").replace("450000", "1800").replace("Montreal", city).replace("\"bedrooms\":3", "\"bedrooms\":1"));
        act(OWNER, rental + "/publish");
        String base = "?city=" + city;
        assertThat(search(base).get("total").asInt()).isEqualTo(2);
        assertThat(listed(base + "&type=RENT", rental)).isTrue();
        assertThat(listed(base + "&type=RENT", house)).isFalse();
        assertThat(listed(base + "&bedrooms=3", house)).isTrue();
        assertThat(listed(base + "&bedrooms=3", rental)).isFalse();
        assertThat(listed(base + "&min=1000&max=2000", rental)).isTrue();
        assertThat(listed(base + "&min=1000&max=2000", house)).isFalse();
        assertThat(listed(base + "&group=land", house)).isFalse();
        assertThat(listed(base + "&amenity=GARAGE", house)).isTrue();
        assertThat(listed(base + "&amenity=POOL", house)).isFalse();
        assertThat(search(base + "&sort=price_asc").get("items").get(0).get("id").asLong()).isEqualTo(rental);
        assertThat(search(base + "&size=1").get("more").asBoolean()).isTrue();
        mvc.perform(get(MARKET + "?type=EXPLOIT")).andExpect(status().isBadRequest());
    }

    @Test
    void privateLocationDetailsStayHiddenUnlessTheBrokerShowsThem() throws Exception {
        licenseRealEstate(OWNER);
        long id = createProperty(OWNER, house(uniqueReference(),
                ",\"addressLine\":\"12 Hidden Lane\",\"postalCode\":\"H2X1Y4\",\"latitude\":45.508888,\"longitude\":-73.561668"));
        act(OWNER, id + "/publish");
        String hidden = mvc.perform(get(MARKET + "/" + id)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(hidden).doesNotContain("Hidden Lane").doesNotContain("H2X1Y4").doesNotContain("45.508888");
        assertThat(json.readTree(hidden).get("latitude").decimalValue().doubleValue()).isEqualTo(45.51);
        jdbc.update("update property_detail set show_address=true where product_id=?", id);
        String shown = mvc.perform(get(MARKET + "/" + id)).andReturn().getResponse().getContentAsString();
        assertThat(shown).contains("12 Hidden Lane").contains("45.508888");
    }

    @Test
    void companyProfileShowsPropertiesOnlyWhileItHasPublicListings() throws Exception {
        licenseRealEstate(OWNER);
        long company = companyId(OWNER);
        // The demo company is shared by every test class: remember its publication state and put it back afterwards.
        var before = jdbc.queryForMap("select directory_visible,storefront_published,storefront_slug from company where id=?", company);
        try {
            jdbc.update("update company set storefront_published=true,directory_visible=true,storefront_slug=coalesce(storefront_slug,concat('shop-',id)) where id=?", company);
            String slug = jdbc.queryForObject("select storefront_slug from company where id=?", String.class, company);
            long id = publishedHouse(OWNER);
            String profile = "/webmall/api/v1/marketplace/sellers/" + slug;
            assertThat(json.readTree(mvc.perform(get(profile)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                    .get("properties").asBoolean()).isTrue();
            assertThat(listed("?merchant=" + slug + "&size=60", id)).isTrue();
            jdbc.update("update property_detail set listing_status='ARCHIVED' where company_id=?", company);
            assertThat(json.readTree(mvc.perform(get(profile)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                    .get("properties").asBoolean()).isFalse();
            assertThat(search("?merchant=" + slug).get("total").asInt()).isZero();
        } finally {
            jdbc.update("update company set directory_visible=?,storefront_published=?,storefront_slug=? where id=?",
                    before.get("directory_visible"), before.get("storefront_published"), before.get("storefront_slug"), company);
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    com.webmall.rewards.RewardService rewards;

    @Test
    void marketplaceRewardsNeverDiscountAnAskingPrice() throws Exception {
        long id = publishedHouse(OWNER);
        long owner = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        jdbc.update("""
            insert into reward(name,owner_type,scope,currency,percent_off,starts_at,combinable,priority,created_by)
            values ('Everything half price','WEBMALL','MARKETPLACE','CAD',50,current_timestamp - interval '1' day,true,1,?)
            """, owner);
        try {
            assertThat(rewards.offers(java.util.List.of(id))).isEmpty();
            JsonNode detail = json.readTree(mvc.perform(get(MARKET + "/" + id)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertThat(detail.get("price").decimalValue()).isEqualByComparingTo("450000");
            assertThat(detail.has("offer")).isFalse();
        } finally {
            // One database serves every test class: never leave a store-wide discount behind.
            jdbc.update("delete from reward where name='Everything half price'");
        }
    }

    @Test
    void propertiesNeverEnterTheShoppingCatalog() throws Exception {
        long id = publishedHouse(OWNER);
        String products = mvc.perform(get("/webmall/api/v1/marketplace/products?size=60")).andReturn().getResponse().getContentAsString();
        assertThat(products).doesNotContain("\"id\":" + id + ",");
        mvc.perform(get("/webmall/api/v1/marketplace/products/" + id)).andExpect(status().isNotFound());
    }
}
