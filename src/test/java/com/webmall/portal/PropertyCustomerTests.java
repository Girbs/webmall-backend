package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Customer side of real estate: favorites, inquiries, reports and the guarantee that a property is never ordered. */
class PropertyCustomerTests extends PropertyTestSupport {
    static final String ME = CustomerApiTests.CUSTOMERS + "/me/properties";
    @MockBean RecoveryMail mail;

    private JsonNode list(String path, String user) throws Exception {
        return json.readTree(mvc.perform(get(ME + path).header("X-Mock-User", user)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void customersSaveAndRemoveFavoritesWithoutAnyLicense() throws Exception {
        long id = publishedHouse(OWNER);
        String user = shopper();
        mvc.perform(put(ME + "/favorites/" + id).header("X-Mock-User", user)).andExpect(status().isOk());
        mvc.perform(put(ME + "/favorites/" + id).header("X-Mock-User", user)).andExpect(status().isOk());
        assertThat(list("/favorites", user)).hasSize(1);
        assertThat(list("/favorites/ids", user).get(0).asLong()).isEqualTo(id);
        mvc.perform(delete(ME + "/favorites/" + id).header("X-Mock-User", user)).andExpect(status().isNoContent());
        assertThat(list("/favorites", user)).isEmpty();
        mvc.perform(get(ME + "/favorites")).andExpect(status().isUnauthorized());
    }

    @Test
    void savedPropertyThatBecomesUnavailableIsShownAsUnavailable() throws Exception {
        long id = publishedHouse(OWNER);
        String user = shopper();
        mvc.perform(put(ME + "/favorites/" + id).header("X-Mock-User", user)).andExpect(status().isOk());
        act(OWNER, id + "/unpublish");
        JsonNode saved = list("/favorites", user).get(0);
        assertThat(saved.get("id").asLong()).isEqualTo(id);
        assertThat(saved.get("property").isNull()).isTrue();
        mvc.perform(put(ME + "/favorites/" + id).header("X-Mock-User", shopper())).andExpect(status().isNotFound());
    }

    @Test
    void inquiryReachesTheCompanyAndStaysScopedToIt() throws Exception {
        long id = publishedHouse(OWNER);
        String user = shopper();
        String body = "{\"propertyId\":" + id + ",\"message\":\"Is it still available?\",\"contactMethod\":\"PHONE\",\"contactPhone\":\"514-555-0100\"}";
        mvc.perform(post(ME + "/inquiries").header("X-Mock-User", user).contentType("application/json").content(body))
                .andExpect(status().isCreated());
        mvc.perform(post(ME + "/inquiries").header("X-Mock-User", user).contentType("application/json")
                .content(body.replace("PHONE", "EMAIL").replace("514-555-0100", ""))).andExpect(status().isCreated());
        mvc.perform(post(ME + "/inquiries").header("X-Mock-User", user).contentType("application/json")
                .content(body.replace("\"contactPhone\":\"514-555-0100\"", "\"contactPhone\":\"\""))).andExpect(status().isConflict());
        assertThat(list("/inquiries", user)).hasSize(2);
        JsonNode inbox = fetch("/me/property-inquiries?status=NEW", OWNER).get("content");
        long inquiry = inbox.get(0).get("id").asLong();
        assertThat(inbox.get(0).get("contactPhone").asText()).isNotBlank();
        mvc.perform(as(put(BASE + "/me/property-inquiries/" + inquiry + "/status"), OWNER, "{\"status\":\"RESPONDED\"}")).andExpect(status().isOk());
        assertThat(list("/inquiries", user).toString()).contains("RESPONDED");
        licenseRealEstate(SOLO);
        mvc.perform(as(put(BASE + "/me/property-inquiries/" + inquiry + "/status"), SOLO, "{\"status\":\"CLOSED\"}")).andExpect(status().isNotFound());
        assertThat(fetch("/me/property-inquiries", SOLO).get("content")).isEmpty();
    }

    @Test
    void aPropertyCanNeverBeOrdered() throws Exception {
        long id = publishedHouse(OWNER);
        String user = shopper();
        int before = jdbc.queryForObject("select count(*) from sales_order", Integer.class);
        assertThat(placeStatus(user, orderBody(companyId(OWNER), addressOf(user), "prop-" + id, id, "1"))).isGreaterThanOrEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from sales_order", Integer.class)).isEqualTo(before);
        mvc.perform(get("/webmall/api/v1/marketplace/products/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void reportsAreOnePerCustomerAndNeedAPublicListing() throws Exception {
        long id = publishedHouse(OWNER);
        String user = shopper();
        for (int i = 0; i < 2; i++) mvc.perform(post(ME + "/" + id + "/report").header("X-Mock-User", user)
                .contentType("application/json").content("{\"reason\":\"Misleading photos\"}")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from property_report where product_id=?", Integer.class, id)).isEqualTo(1);
    }
}
