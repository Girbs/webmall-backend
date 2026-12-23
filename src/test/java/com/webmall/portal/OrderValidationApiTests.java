package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What an order refuses, and that a refused order never reserves a single unit. */
class OrderValidationApiTests extends OrderTestSupport {

    @Test
    void refusedOrdersReserveNothing() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "4");
        long free = pricedProduct(OWNER, "UNIT", "0");
        long measured = pricedProduct(OWNER, "KILOGRAM", "4");
        stockIn(OWNER, branch, product, "10", "1");
        stockIn(OWNER, branch, free, "10", "1");
        stockIn(OWNER, branch, measured, "10", "1");
        String shopper = shopper();
        long address = addressOf(shopper);

        // whole-unit products take no decimals; a product without a sale price cannot be ordered; a measured one may
        assertThat(placeStatus(shopper, orderBody(company, address, null, product, "1.5"))).isEqualTo(409);
        assertThat(placeStatus(shopper, orderBody(company, address, null, free, "1"))).isEqualTo(409);
        assertThat(placeStatus(shopper, orderBody(company, address, null, product, "0"))).isEqualTo(400);
        assertThat(placeStatus(shopper, orderBody(company, address, null, product, "-2"))).isEqualTo(400);
        assertThat(placeStatus(shopper, "{\"companyId\":" + company + ",\"addressId\":" + address
                + ",\"lines\":[]}")).isEqualTo(400);
        // unknown or foreign products and companies are "not found"
        assertThat(placeStatus(shopper, orderBody(company, address, null, 999999, "1"))).isEqualTo(404);
        long soloProduct = pricedProduct(SOLO, "UNIT", "4");
        assertThat(placeStatus(shopper, orderBody(company, address, null, soloProduct, "1"))).isEqualTo(404);
        assertThat(placeStatus(shopper, orderBody(999999, address, null, product, "1"))).isEqualTo(404);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");
        assertThat(onHand(OWNER, branch, free)).isEqualByComparingTo("10");

        assertThat(placeStatus(shopper, orderBody(company, address, null, measured, "2.5"))).isEqualTo(201);
        assertThat(onHand(OWNER, branch, measured)).isEqualByComparingTo("7.5");
    }

    @Test
    void anInactiveProductOrAddressAndACompanyNotSellingOnlineAreRefused() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "4");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long address = addressOf(shopper);

        // the solo service provider sells no goods online
        long soloCompany = companyId(SOLO);
        long soloProduct = pricedProduct(SOLO, "UNIT", "4");
        assertThat(placeStatus(shopper, orderBody(soloCompany, address, null, soloProduct, "1"))).isEqualTo(409);

        // someone else's address is "not found"; one's own inactive address is refused
        String other = shopper();
        assertThat(placeStatus(shopper, orderBody(company, addressOf(other), null, product, "1"))).isEqualTo(404);
        String home = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get(CustomerApiTests.CUSTOMERS + "/me/addresses").header("X-Mock-User", shopper))
                .andReturn().getResponse().getContentAsString();
        long version = json.readTree(home).get(0).get("version").asLong();
        mvc.perform(put(CustomerApiTests.CUSTOMERS + "/me/addresses/" + address).header("X-Mock-User", shopper)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Home\",\"recipientName\":\"Sam\",\"addressLine1\":\"1 Main\",\"city\":\"Montreal\","
                        + "\"postalCode\":\"H2X\",\"country\":\"CA\",\"status\":\"INACTIVE\",\"version\":" + version + "}"))
                .andExpect(status().isOk());
        assertThat(placeStatus(shopper, orderBody(company, address, null, product, "1"))).isEqualTo(409);

        // a deactivated product leaves the shop
        String buyer = shopper();
        for (JsonNode listed : fetch("/me/products", OWNER)) {
            if (listed.get("id").asLong() == product) {
                mvc.perform(as(put(BASE + "/me/products/" + product), OWNER, "{\"sku\":\"" + listed.get("sku").asText()
                        + "\",\"name\":\"" + listed.get("name").asText() + "\",\"unit\":\"UNIT\",\"salePrice\":4,"
                        + "\"status\":\"INACTIVE\",\"version\":" + listed.get("version").asLong() + "}"))
                        .andExpect(status().isOk());
            }
        }
        assertThat(placeStatus(buyer, orderBody(company, addressOf(buyer), null, product, "1"))).isEqualTo(409);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");
    }
}
