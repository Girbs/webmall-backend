package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Who may do what with an order, and which orders they can see. */
class OrderAccessTests extends OrderApiTestSupport {

    @Test
    void staffSellInTheirOwnLocationButCannotCancelRefundOrChangePrices() throws Exception {
        long store = locationIdByCode(OWNER, "DT01");
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORA", store, 10);

        mvc.perform(as(post(ORDERS), STAFF, orderBody(main, false, orderLine(item, 1)))).andExpect(statusIs(403));
        mvc.perform(as(post(ORDERS), STAFF, orderBody(store, false, pricedLine(item, 1, "5.00", "0"))))
                .andExpect(statusIs(403));
        long id = placeOrder(STAFF, orderBody(store, true, orderLine(item, 2))).get("id").asLong();
        assertThat(reserved(store, item)).isEqualTo(2);

        step(STAFF, id, "cancel", "{\"reason\":\"No\"}", 403);
        assertThat(step(STAFF, id, "pack").get("status").asText()).isEqualTo("PACKED");
        assertThat(step(STAFF, id, "complete").get("status").asText()).isEqualTo("COMPLETED");
        step(STAFF, id, "refund", "{\"reason\":\"No\",\"restock\":true}", 403);

        JsonNode refunded = step(MANAGER, id, "refund", "{\"reason\":\"Returned\",\"restock\":true}", 200);
        assertThat(refunded.get("refundedBy").asText()).isEqualTo(MANAGER);
        assertThat(onHand(OWNER, store, item)).isEqualTo(10);
    }

    @Test
    void peopleOnlySeeAndTouchOrdersAtTheirOwnLocations() throws Exception {
        long store = locationIdByCode(OWNER, "DT01");
        long warehouse = locationIdByCode(OWNER, "WH01");
        Item atStore = stocked("ORI", store, 5);
        Item atWarehouse = stocked("ORJ", warehouse, 5);
        long inStore = placeOrder(OWNER, orderBody(store, false, orderLine(atStore, 1))).get("id").asLong();
        long inWarehouse = placeOrder(OWNER, orderBody(warehouse, false, orderLine(atWarehouse, 1))).get("id").asLong();

        List<Long> staffSees = new ArrayList<>();
        fetch("/me/orders?size=100", STAFF).get("content").forEach(o -> staffSees.add(o.get("id").asLong()));
        assertThat(staffSees).contains(inStore).doesNotContain(inWarehouse);
        mvc.perform(get(ORDERS + "/" + inWarehouse).header("X-Mock-User", STAFF)).andExpect(statusIs(404));
        mvc.perform(get(ORDERS + "?locationId=" + warehouse).header("X-Mock-User", STAFF)).andExpect(statusIs(403));
        step(STAFF, inWarehouse, "confirm", "{}", 404);
        step(MANAGER, inWarehouse, "confirm", "{}", 404);
        assertThat(fetch("/me/orders/" + inWarehouse, OWNER).get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void anotherMerchantCannotSeeOrTouchAnOrder() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORK", main, 5);
        long id = placeOrder(OWNER, orderBody(main, false, orderLine(item, 1))).get("id").asLong();

        mvc.perform(get(ORDERS + "/" + id).header("X-Mock-User", SOLO)).andExpect(statusIs(404));
        step(SOLO, id, "confirm", "{}", 404);
        step(SOLO, id, "cancel", "{\"reason\":\"x\"}", 404);
        editOrder(SOLO, id, orderBody(defaultLocationId(SOLO), false, orderLine(item, 1)), 404);
        mvc.perform(as(post(ORDERS), SOLO, orderBody(main, false, orderLine(item, 1)))).andExpect(statusIs(404));
        assertThat(fetch("/me/orders?size=100", SOLO).get("content")).isEmpty();
        assertThat(fetch("/me/orders/stats", SOLO).get("statuses")).isEmpty();
    }
}
