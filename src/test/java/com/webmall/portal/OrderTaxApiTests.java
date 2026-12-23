package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Prices and tax are copied onto the order: tax added on top, or already inside the price, per the company's setting. */
class OrderTaxApiTests extends OrderTestSupport {

    private static int sequence;

    /** A brand new company (so its tax settings are its own) with one stocked product; returns {owner, companyId}. */
    private String[] newCompany(boolean pricesIncludeTax, String taxRate) throws Exception {
        int n = ++sequence + (int) (System.nanoTime() % 100000);
        String owner = "taxowner" + n + "@orders.test";
        String body = "{\"legalName\":\"Tax " + n + " Ltd\",\"displayName\":\"Tax " + n + "\",\"merchantType\":\"ENTERPRISE\","
                + "\"businessCategory\":\"RETAIL\",\"email\":\"tax" + n + "@orders.test\",\"country\":\"CA\","
                + "\"currency\":\"CAD\",\"timezone\":\"America/Toronto\",\"sellsOnline\":true,\"sellsInStore\":false,"
                + "\"offersServices\":false,\"ownerFullName\":\"Tess Taxer\",\"ownerEmail\":\"" + owner + "\"}";
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        JsonNode company = fetch("/me", owner);
        String update = "{\"legalName\":\"Tax " + n + " Ltd\",\"displayName\":\"Tax " + n + "\",\"businessCategory\":\"RETAIL\","
                + "\"email\":\"tax" + n + "@orders.test\",\"currency\":\"CAD\",\"timezone\":\"America/Toronto\","
                + "\"pricesIncludeTax\":" + pricesIncludeTax + ",\"defaultTaxRate\":" + taxRate
                + ",\"sellsOnline\":true,\"sellsInStore\":false,\"offersServices\":false,\"storefrontPublished\":false,"
                + "\"version\":" + company.get("version").asLong() + "}";
        mvc.perform(as(put(BASE + "/me"), owner, update)).andExpect(status().isOk());
        return new String[] {owner, String.valueOf(company.get("id").asLong())};
    }

    @Test
    void taxIsAddedOnTopWhenPricesExcludeIt() throws Exception {
        String[] company = newCompany(false, "10");
        long product = pricedProduct(company[0], "UNIT", "10");
        stockIn(company[0], defaultBranchId(company[0]), product, "20", "1");
        String shopper = shopper();

        JsonNode placed = order(shopper, orderBody(Long.parseLong(company[1]), addressOf(shopper), null, product, "10"), 201);
        assertThat(placed.get("currency").asText()).isEqualTo("CAD");
        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("100");
        assertThat(placed.get("taxTotal").decimalValue()).isEqualByComparingTo("10");
        assertThat(placed.get("total").decimalValue()).isEqualByComparingTo("110");
    }

    @Test
    void taxIsPartOfThePriceWhenPricesIncludeIt() throws Exception {
        String[] company = newCompany(true, "15");
        long product = pricedProduct(company[0], "UNIT", "11.5");
        stockIn(company[0], defaultBranchId(company[0]), product, "20", "1");
        String shopper = shopper();

        JsonNode placed = order(shopper, orderBody(Long.parseLong(company[1]), addressOf(shopper), null, product, "10"), 201);
        // 10 x 11.50 = 115 already contains 15% tax: 115 - 115 / 1.15 = 15
        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("115");
        assertThat(placed.get("taxTotal").decimalValue()).isEqualByComparingTo("15");
        assertThat(placed.get("total").decimalValue()).isEqualByComparingTo("115");
    }

    @Test
    void laterPriceAndTaxChangesNeverTouchAnOrderAlreadyPlaced() throws Exception {
        String[] company = newCompany(false, "5");
        long branch = defaultBranchId(company[0]);
        long product = pricedProduct(company[0], "UNIT", "10");
        stockIn(company[0], branch, product, "20", "1");
        String shopper = shopper();
        long id = order(shopper, orderBody(Long.parseLong(company[1]), addressOf(shopper), null, product, "2"), 201)
                .get("id").asLong();

        JsonNode current = fetch("/me", company[0]);
        String update = "{\"legalName\":\"" + current.get("legalName").asText() + "\",\"displayName\":\""
                + current.get("displayName").asText() + "\",\"businessCategory\":\"RETAIL\",\"email\":\""
                + current.get("email").asText() + "\",\"currency\":\"CAD\",\"timezone\":\"America/Toronto\","
                + "\"pricesIncludeTax\":true,\"defaultTaxRate\":30,\"sellsOnline\":true,\"sellsInStore\":false,"
                + "\"offersServices\":false,\"storefrontPublished\":false,\"version\":" + current.get("version").asLong() + "}";
        mvc.perform(as(put(BASE + "/me"), company[0], update)).andExpect(status().isOk());

        JsonNode kept = json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get(ORDERS + "/" + id).header("X-Mock-User", shopper)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(kept.get("pricesIncludeTax").asBoolean()).isFalse();
        assertThat(kept.get("taxRate").decimalValue()).isEqualByComparingTo("5");
        assertThat(kept.get("total").decimalValue()).isEqualByComparingTo("21");
    }
}
