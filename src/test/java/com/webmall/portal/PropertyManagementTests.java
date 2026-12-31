package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Merchant-side property management: license gate, category-driven rules, lifecycle and isolation from products. */
class PropertyManagementTests extends PropertyTestSupport {

    private String state(long id, String user) throws Exception {
        return fetch("/me/properties/" + id, user).get("listingStatus").asText();
    }

    @Test
    void companyWithoutRealEstateLicenseCannotCreateOrPublish() throws Exception {
        // A company of its own: the shared demo companies are licensed by other tests in the same run.
        String owner = "unlicensed" + System.nanoTime() + "@shop.test";
        onboard("""
            {"legalName":"Plain Ltd","displayName":"Plain","merchantType":"INDIVIDUAL","businessCategory":"RETAIL",
             "email":"plain%d@shop.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":true,"sellsInStore":false,"offersServices":false,
             "ownerFullName":"Owner","ownerEmail":"%s"}""".formatted(System.nanoTime(), owner));
        mvc.perform(as(post(PROPERTIES), owner, house(uniqueReference(), ""))).andExpect(status().isForbidden());
        mvc.perform(get(PROPERTIES).header("X-Mock-User", owner)).andExpect(status().isForbidden());
        mvc.perform(as(post(PROPERTIES + "/1/publish"), owner, "")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from property_detail d join product p on p.id=d.product_id where p.company_id=?",
                Integer.class, companyId(owner))).isZero();
    }

    @Test
    void licensedCompanyRunsTheWholeLifecycle() throws Exception {
        licenseRealEstate(OWNER);
        long id = createProperty(OWNER, house(uniqueReference(), ""));
        assertThat(state(id, OWNER)).isEqualTo("DRAFT");
        act(OWNER, id + "/publish");
        assertThat(state(id, OWNER)).isEqualTo("PUBLISHED");
        mvc.perform(as(put(PROPERTIES + "/" + id + "/availability"), OWNER, "{\"value\":\"SOLD\"}")).andExpect(status().isOk());
        assertThat(fetch("/me/properties/" + id, OWNER).get("availability").asText()).isEqualTo("SOLD");
        act(OWNER, id + "/unpublish");
        assertThat(state(id, OWNER)).isEqualTo("DRAFT");
        act(OWNER, id + "/archive");
        assertThat(state(id, OWNER)).isEqualTo("ARCHIVED");
        JsonNode copy = json.readTree(mvc.perform(as(post(PROPERTIES + "/" + id + "/duplicate"), OWNER, ""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(state(copy.get("id").asLong(), OWNER)).isEqualTo("DRAFT");
    }

    @Test
    void formRulesFollowThePropertyType() throws Exception {
        licenseRealEstate(OWNER);
        String land = "{\"reference\":\"" + uniqueReference() + "\",\"title\":\"Field\",\"categoryId\":"
                + categoryId("property-land-vacant") + ",\"transactionType\":\"SALE\",\"price\":90000,"
                + "\"country\":\"CA\",\"city\":\"Laval\",\"bedrooms\":4}";
        mvc.perform(as(post(PROPERTIES), OWNER, land)).andExpect(status().isConflict());
        long id = createProperty(OWNER, land.replace(",\"bedrooms\":4", ",\"landArea\":5000"));
        act(OWNER, id + "/publish");

        long incomplete = createProperty(OWNER, house(uniqueReference(), "").replace(",\"bedrooms\":3", ""));
        mvc.perform(as(post(PROPERTIES + "/" + incomplete + "/publish"), OWNER, "")).andExpect(status().isConflict());
        mvc.perform(as(post(PROPERTIES), OWNER, house(uniqueReference(), "").replace("\"SALE\"", "\"RENT\"")))
                .andExpect(status().isConflict());
    }

    @Test
    void propertiesStayOutOfProductApisAndOtherCompanies() throws Exception {
        licenseRealEstate(OWNER);
        long id = createProperty(OWNER, house(uniqueReference(), ""));
        mvc.perform(get(BASE + "/me/products/" + id).header("X-Mock-User", OWNER)).andExpect(status().isNotFound());
        for (JsonNode product : fetch("/me/products", OWNER)) assertThat(product.get("id").asLong()).isNotEqualTo(id);
        licenseRealEstate(SOLO);
        mvc.perform(get(PROPERTIES + "/" + id).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        mvc.perform(as(post(PROPERTIES + "/" + id + "/publish"), SOLO, "")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select online or in_store from product where id=?", Boolean.class, id)).isFalse();
    }

    @Test
    void propertiesCannotBeTurnedIntoStockedOrOrderableProducts() throws Exception {
        licenseRealEstate(OWNER);
        long id = createProperty(OWNER, house(uniqueReference(), ""));
        mvc.perform(get(BASE + "/me/products/" + id + "/configurations").header("X-Mock-User", OWNER)).andExpect(status().isNotFound());
        mvc.perform(as(put(BASE + "/me/products/" + id), OWNER, "{\"sku\":\"X\",\"name\":\"X\",\"online\":true,\"salePrice\":5,\"version\":0}"))
                .andExpect(status().isNotFound());
        // The database refuses a property that is sold online, in store or with variants, whatever the application does.
        for (String column : new String[]{"online", "in_store", "varied"})
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("update product set " + column + "=true where id=?", id))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from product_variant where product_id=?", Integer.class, id)).isZero();
    }

    @Test
    void photoRoutesFollowTheRealEstatePermissionsAndTheCompanyBoundary() throws Exception {
        licenseRealEstate(OWNER);
        long id = createProperty(OWNER, house(uniqueReference(), ""));
        String images = BASE + "/me/products/" + id + "/images";
        mvc.perform(get(images).header("X-Mock-User", OWNER)).andExpect(status().isOk());
        // Staff hold PRODUCT_VIEW but not PROPERTY_VIEW, so the product image route must not open a property to them.
        mvc.perform(get(images).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(as(post(images + "/authorize"), STAFF, "{\"contentType\":\"image/png\",\"size\":100}")).andExpect(status().isForbidden());
        licenseRealEstate(SOLO);
        mvc.perform(get(images).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
    }

    @Test
    void staffAndManagerSetsDoNotGrantRealEstateAccess() throws Exception {
        licenseRealEstate(OWNER);
        // Brokers get PROPERTY_* only through a custom permission set built by the owner, never implicitly.
        mvc.perform(get(PROPERTIES).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(as(post(PROPERTIES), STAFF, house(uniqueReference(), ""))).andExpect(status().isForbidden());
        mvc.perform(get(PROPERTIES).header("X-Mock-User", MANAGER)).andExpect(status().isForbidden());
    }
}
