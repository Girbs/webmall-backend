package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Transfers take stock FIFO from the source lots, hold it in transit, and create new lots on receipt. */
class TransferApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    static String transferBody(long from, long to, long productId, String quantity) {
        return "{\"sourceBranchId\":" + from + ",\"destinationBranchId\":" + to + ",\"lines\":[{\"productId\":" + productId
                + ",\"quantity\":" + quantity + "}]}";
    }

    JsonNode send(String user, long from, long to, long productId, String quantity) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/transfers"), user, transferBody(from, to, productId, quantity)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    void act(String user, long transferId, String action, int expected) throws Exception {
        mvc.perform(as(post(BASE + "/me/transfers/" + transferId + "/" + action), user, ""))
                .andExpect(status().is(expected));
    }

    @Test
    void stockLeavesTheOldestLotsFirstAndArrivesAsNewLotsWithTheSameCost() throws Exception {
        long warehouse = branchIdByCode(OWNER, "WH01");
        long store = branchIdByCode(OWNER, "DT01");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, warehouse, product, "5", "1.00");
        stockIn(OWNER, warehouse, product, "5", "2.00");

        JsonNode transfer = send(OWNER, warehouse, store, product, "7");
        assertThat(transfer.get("status").asText()).isEqualTo("IN_TRANSIT");
        assertThat(transfer.get("reference").asText()).startsWith("TRF-");
        // 5 from the first lot, 2 from the second: the oldest lot is drained first
        JsonNode lines = transfer.get("lines");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).get("quantity").decimalValue()).isEqualByComparingTo("5");
        assertThat(lines.get(1).get("quantity").decimalValue()).isEqualByComparingTo("2");
        assertThat(lines.get(0).get("sourceStockId").asLong()).isLessThan(lines.get(1).get("sourceStockId").asLong());

        // in transit: gone from the source, not yet in the destination
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("3");
        assertThat(onHand(OWNER, store, product)).isEqualByComparingTo("0");

        act(OWNER, transfer.get("id").asLong(), "receive", 200);
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("3");
        assertThat(onHand(OWNER, store, product)).isEqualByComparingTo("7");

        BigDecimal valueAtDestination = BigDecimal.ZERO;
        for (JsonNode row : fetch("/me/inventory/stock?branchId=" + store, OWNER)) {
            if (row.get("productId").asLong() == product) {
                valueAtDestination = row.get("value").decimalValue();
            }
        }
        // 5 x 1.00 + 2 x 2.00: the cost travels with the goods
        assertThat(valueAtDestination).isEqualByComparingTo("9");
        JsonNode received = fetch("/me/transfers/" + transfer.get("id").asLong(), OWNER);
        assertThat(received.get("status").asText()).isEqualTo("RECEIVED");
        received.get("lines").forEach(l -> assertThat(l.get("destinationStockId").isNull()).isFalse());
    }

    @Test
    void notEnoughStockWritesNothing() throws Exception {
        long warehouse = branchIdByCode(OWNER, "WH01");
        long store = branchIdByCode(OWNER, "DT01");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, warehouse, product, "3", "1");
        int before = jdbc.queryForObject("select count(*) from stock_transfer", Integer.class);

        mvc.perform(as(post(BASE + "/me/transfers"), OWNER, transferBody(warehouse, store, product, "4")))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from stock_transfer", Integer.class)).isEqualTo(before);
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("3");
        // a product that has no stock there at all
        mvc.perform(as(post(BASE + "/me/transfers"), OWNER, transferBody(store, warehouse, product, "1")))
                .andExpect(status().isConflict());
    }
}
