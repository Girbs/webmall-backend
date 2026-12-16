package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Helpers for the order tests: stocked items, request bodies and the order endpoints. */
abstract class OrderApiTestSupport extends InventoryApiTestSupport {

    static final String ORDERS = BASE + "/me/orders";

    /** A new catalog item (price 10) with {@code quantity} units received at the location. */
    Item stocked(String prefix, long locationId, long quantity) throws Exception {
        Item item = newItem(OWNER, prefix);
        JsonNode reception = createReception(OWNER, receptionBody(locationId, true,
                line(item, quantity, "5.00", "10.00"), ""));
        confirm(OWNER, reception.get("id").asLong(), confirmBody("k-" + item.sku(),
                confirmLine(lineId(reception, item), quantity, 0)));
        return item;
    }

    String orderLine(Item item, long quantity) {
        return "{\"variantId\":%d,\"quantity\":%d}".formatted(item.id(), quantity);
    }

    String pricedLine(Item item, long quantity, String price, String taxRate) {
        return "{\"variantId\":%d,\"quantity\":%d,\"unitPrice\":%s,\"taxRate\":%s}"
                .formatted(item.id(), quantity, price, taxRate);
    }

    String orderBody(long locationId, boolean confirm, String... lines) {
        return """
                {"locationId":%d,"customerName":"Ada Customer","customerEmail":"ada@example.test","confirm":%s,
                 "lines":[%s]}""".formatted(locationId, confirm, String.join(",", lines));
    }

    String deliveryBody(long locationId, String address, String... lines) {
        return """
                {"locationId":%d,"customerName":"Ada Customer","fulfilment":"DELIVERY","deliveryAddress":%s,
                 "confirm":false,"lines":[%s]}""".formatted(locationId, address == null ? "null" : "\"" + address + "\"",
                String.join(",", lines));
    }

    JsonNode placeOrder(String user, String body) throws Exception {
        return json.readTree(mvc.perform(as(post(ORDERS), user, body)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    JsonNode editOrder(String user, long id, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(put(ORDERS + "/" + id), user, body)).andExpect(statusIs(expected))
                .andReturn().getResponse().getContentAsString());
    }

    /** Runs an order action (confirm, pack, complete ...) and checks the HTTP status. */
    JsonNode step(String user, long id, String action, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(post(ORDERS + "/" + id + "/" + action), user, body))
                .andExpect(statusIs(expected)).andReturn().getResponse().getContentAsString());
    }

    JsonNode step(String user, long id, String action) throws Exception {
        return step(user, id, action, "{}", 200);
    }

    JsonNode reasoned(String user, long id, String action) throws Exception {
        return step(user, id, action, "{\"reason\":\"Customer changed their mind\"}", 200);
    }

    long reserved(long locationId, Item item) throws Exception {
        JsonNode row = overview(OWNER, locationId, item);
        return row == null ? 0 : row.get("reserved").asLong();
    }
}
