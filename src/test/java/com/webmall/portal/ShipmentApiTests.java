package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shipping: goods leave in one or several shipments, never more than was ordered, never twice, never while counting. */
class ShipmentApiTests extends OrderTestSupport {

    protected JsonNode ship(String user, long orderId, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/shipments"), user, body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString());
    }

    protected int shipStatus(String user, long orderId, String body) throws Exception {
        return mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/shipments"), user, body))
                .andReturn().getResponse().getStatus();
    }

    private long placed(String shopper, long company, long productId, String quantity) throws Exception {
        return order(shopper, orderBody(company, addressOf(shopper), null, productId, quantity), 201).get("id").asLong();
    }

    @Test
    void anOrderShipsInPartsUntilEverythingHasLeftAndStockDoesNotMove() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "3", "1");
        stockIn(OWNER, branch, product, "7", "2");
        String shopper = shopper();
        long id = placed(shopper, company, product, "8");
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("2");

        // 5 of 8: the order is partially shipped, spread over the lots the order took from (3 + 2)
        JsonNode first = ship(OWNER, id, "{\"carrier\":\"UPS\",\"trackingNumber\":\"1Z999\",\"lines\":[{\"productId\":"
                + product + ",\"quantity\":5}]}", 201);
        assertThat(first.get("reference").asText()).startsWith("SHP-");
        assertThat(first.get("status").asText()).isEqualTo("SHIPPED");
        assertThat(first.get("lines")).hasSize(2);
        assertThat(fetch("/me/orders/" + id, OWNER).get("status").asText()).isEqualTo("PARTIALLY_SHIPPED");

        JsonNode position = fetch("/me/inventory/stock?includeEmpty=true&branchId=" + branch, OWNER).get(0);
        assertThat(position.get("reserved").decimalValue()).isEqualByComparingTo("3");
        assertThat(position.get("physicalOnHand").decimalValue()).isEqualByComparingTo("5");
        assertThat(position.get("physicalValue").decimalValue()).isEqualByComparingTo("10");
        assertThat(position.get("expectedRevenue").decimalValue()).isEqualByComparingTo("10");

        JsonNode lots = fetch("/me/inventory/lots?includeEmpty=true&branchId=" + branch, OWNER);
        assertThat(lots.get(0).get("dispatched").decimalValue()).isEqualByComparingTo("3");
        assertThat(lots.get(1).get("dispatched").decimalValue()).isEqualByComparingTo("2");
        assertThat(lots.get(1).get("reserved").decimalValue()).isEqualByComparingTo("3");
        assertThat(lots.get(1).get("received").decimalValue()).isEqualByComparingTo("7");

        // asking for more than is waiting is refused and ships nothing
        ship(OWNER, id, "{\"lines\":[{\"productId\":" + product + ",\"quantity\":4}]}", 409);
        // no lines means "everything still waiting": the last 3
        JsonNode rest = ship(OWNER, id, "{}", 201);
        assertThat(rest.get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(fetch("/me/orders/" + id, OWNER).get("status").asText()).isEqualTo("SHIPPED");
        ship(OWNER, id, "{}", 409);
        // shipping moved no stock: it was taken when the order was placed
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("2");
        assertThat(jdbc.queryForObject("select coalesce(sum(l.quantity), 0) from shipment_line l where l.order_id = ?",
                java.math.BigDecimal.class, id)).isEqualByComparingTo("8");
    }

    @Test
    void shippingTheSameRequestTwiceOrAtTheSameTimeShipsOnce() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long id = placed(shopper, company, product, "4");

        String body = "{\"clientReference\":\"box-1\",\"lines\":[{\"productId\":" + product + ",\"quantity\":4}]}";
        JsonNode first = ship(OWNER, id, body, 201);
        JsonNode again = ship(OWNER, id, body, 200);
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());

        long second = placed(shopper, company, product, "4");
        ExecutorService pool = Executors.newFixedThreadPool(5);
        int created = 0;
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                calls.add(() -> shipStatus(OWNER, second, "{\"lines\":[{\"productId\":" + product + ",\"quantity\":4}]}"));
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                int code = result.get();
                if (code == 201) {
                    created++;
                } else {
                    assertThat(code).isEqualTo(409);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // five clicks for four units: one shipment, never 20 units out of an order of 4
        assertThat(created).isEqualTo(1);
        assertThat(jdbc.queryForObject("select sum(quantity) from shipment_line where order_id = ?",
                java.math.BigDecimal.class, second)).isEqualByComparingTo("4");
    }
}
