package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who ships, what blocks shipping, delivery confirmation, and what the shopper may follow. */
class ShipmentRulesApiTests extends OrderTestSupport {

    private int shipStatus(String user, long orderId, String body) throws Exception {
        return mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/shipments"), user, body))
                .andReturn().getResponse().getStatus();
    }

    private long placed(String shopper, long company, long productId, String quantity) throws Exception {
        return order(shopper, orderBody(company, addressOf(shopper), null, productId, quantity), 201).get("id").asLong();
    }

    @Test
    void shippingNeedsThePermissionInTheBranchThatFulfilsTheOrder() throws Exception {
        long company = companyId(OWNER);
        long main = defaultBranchId(OWNER);
        long east = branchIdByCode(OWNER, "EAST");
        String shopper = shopper();
        long mainProduct = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, main, mainProduct, "5", "1");
        long eastProduct = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, east, eastProduct, "5", "1");
        long fromMain = placed(shopper, company, mainProduct, "1");
        long fromEast = placed(shopper, company, eastProduct, "1");

        // staff only look; the manager works in MAIN but not in EAST
        assertThat(shipStatus(STAFF, fromMain, "{}")).isEqualTo(403);
        assertThat(shipStatus(MANAGER, fromEast, "{}")).isEqualTo(403);
        assertThat(shipStatus(SOLO, fromMain, "{}")).isEqualTo(404);
        long shipment = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + fromMain + "/shipments"), MANAGER, "{}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        assertThat(fetch("/me/shipments/" + shipment, MANAGER).get("orderId").asLong())
                .isEqualTo(fromMain);
        mvc.perform(get(BASE + "/me/shipments/" + shipment).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        for (JsonNode seen : fetch("/me/shipments", MANAGER)) {
            assertThat(seen.get("branchId").asLong()).isNotEqualTo(east);
        }
    }

    @Test
    void cancelledOrdersDoNotShipAndABranchBeingCountedShipsNothing() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long cancelled = placed(shopper, company, product, "2");
        shopperAction(shopper, cancelled, "cancel", 200);
        assertThat(shipStatus(OWNER, cancelled, "{}")).isEqualTo(409);

        long id = placed(shopper, company, product, "2");
        long countId = startCount(OWNER, branch).get("id").asLong();
        assertThat(shipStatus(OWNER, id, "{}")).isEqualTo(409);
        mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/cancel"), OWNER, "")).andExpect(status().isOk());
        assertThat(shipStatus(OWNER, id, "{}")).isEqualTo(201);
        // a shipped order cannot be cancelled any more, and the stock stays gone
        shopperAction(shopper, id, "cancel", 409);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
    }

    @Test
    void deliveryIsConfirmedOnceAndTheShopperFollowsTheirOwnShipmentsOnly() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        String stranger = shopper();
        long id = placed(shopper, company, product, "3");
        long shipment = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + id + "/shipments"), OWNER,
                        "{\"carrier\":\"Purolator\",\"trackingNumber\":\"PU123\",\"notes\":\"fragile, staff only\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();

        for (int i = 0; i < 2; i++) {
            mvc.perform(as(post(BASE + "/me/shipments/" + shipment + "/deliver"), OWNER, ""))
                    .andExpect(status().isOk());
        }
        assertThat(fetch("/me/shipments/" + shipment, OWNER).get("status").asText()).isEqualTo("DELIVERED");
        mvc.perform(as(post(BASE + "/me/shipments/" + shipment + "/deliver"), STAFF, "")).andExpect(status().isForbidden());

        JsonNode mine = json.readTree(mvc.perform(get(ORDERS + "/" + id + "/shipments").header("X-Mock-User", shopper))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("status").asText()).isEqualTo("DELIVERED");
        assertThat(mine.get(0).get("trackingNumber").asText()).isEqualTo("PU123");
        assertThat(mine.get(0).get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("3");
        // the shopper never sees staff notes, branches or lots
        assertThat(mine.toString()).doesNotContain("notes").doesNotContain("branchId").doesNotContain("orderLineId");
        mvc.perform(get(ORDERS + "/" + id + "/shipments").header("X-Mock-User", stranger)).andExpect(status().isNotFound());
        mvc.perform(get(ORDERS + "/" + id + "/shipments").header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
    }
}
