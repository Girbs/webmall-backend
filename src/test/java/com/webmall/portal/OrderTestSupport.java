package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Helpers shared by the order tests: a priced product, a shopper with an address, and placing orders. */
abstract class OrderTestSupport extends PortalApiTestSupport {

    static final String ORDERS = CustomerApiTests.CUSTOMERS + "/me/orders";

    @Autowired
    protected JdbcTemplate jdbc;

    protected long companyId(String user) throws Exception {
        return fetch("/me/session", user).get("companyId").asLong();
    }

    /** A new active product of the user's company with a sale price. */
    protected long pricedProduct(String user, String unit, String price) throws Exception {
        jdbc.update("update company set storefront_published=true, storefront_slug=concat('shop-',id) where id=? and sells_online=true and storefront_slug is null", companyId(user));
        String sku = "ORD-" + System.nanoTime();
        String body = "{\"sku\":\"" + sku + "\",\"name\":\"Item " + sku + "\",\"unit\":\"" + unit
                + "\",\"online\":true,\"salePrice\":" + price + "}";
        return json.readTree(mvc.perform(as(post(BASE + "/me/products"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    /** A registered shopper with one default address; returns the e-mail used as the mock identity. */
    protected String shopper() throws Exception {
        String email = CustomerApiTests.uniqueEmail();
        mvc.perform(post(CustomerApiTests.CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"fullName\":\"Sam Shopper\"}")).andExpect(status().isCreated());
        mvc.perform(post(CustomerApiTests.CUSTOMERS + "/me/addresses").header("X-Mock-User", email)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Home\",\"recipientName\":\"Sam Shopper\",\"addressLine1\":\"1 Main St\","
                        + "\"city\":\"Montreal\",\"postalCode\":\"H2X 1Y4\",\"country\":\"CA\"}"))
                .andExpect(status().isCreated());
        return email;
    }

    protected long addressOf(String shopper) throws Exception {
        return json.readTree(mvc.perform(get(CustomerApiTests.CUSTOMERS + "/me/addresses")
                        .header("X-Mock-User", shopper)).andReturn().getResponse().getContentAsString())
                .get(0).get("id").asLong();
    }

    protected static String orderBody(long companyId, long addressId, String clientReference, long productId,
                                      String quantity) {
        return "{\"companyId\":" + companyId + ",\"addressId\":" + addressId
                + (clientReference == null ? "" : ",\"clientReference\":\"" + clientReference + "\"")
                + ",\"lines\":[{\"productId\":" + productId + ",\"quantity\":" + quantity + "}]}";
    }

    protected int placeStatus(String shopper, String body) throws Exception {
        return mvc.perform(post(ORDERS).header("X-Mock-User", shopper).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse().getStatus();
    }

    protected JsonNode order(String shopper, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(post(ORDERS).header("X-Mock-User", shopper)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString());
    }

    protected void shopperAction(String shopper, long orderId, String action, int expected) throws Exception {
        mvc.perform(post(ORDERS + "/" + orderId + "/" + action).header("X-Mock-User", shopper))
                .andExpect(status().is(expected));
    }
}
