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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Transfers in two steps (in transit), their cost, and who may do what. */
class TransferFlowTests extends InventoryApiTestSupport {

    /** Puts 10 units at 6.00 each (5.00 + 1.00 transport) into the warehouse. */
    Item stockedWarehouseItem(String prefix) throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        Item item = newItem(OWNER, prefix);
        JsonNode reception = createReception(OWNER, receptionBody(warehouse, true, line(item, 10, "5.00", "12.00"),
                expense("TRANSPORT", "10.00", "VALUE")));
        confirm(OWNER, reception.get("id").asLong(), confirmBody("w1", confirmLine(lineId(reception, item), 10, 0)));
        return item;
    }

    String transferBody(long from, long to, Item item, long quantity, Boolean immediate) {
        return """
                {"fromLocationId":%d,"toLocationId":%d,"reference":"WB-1","receiveImmediately":%s,
                 "lines":[{"variantId":%d,"quantity":%d}]}""".formatted(from, to, immediate, item.id(), quantity);
    }

    JsonNode send(String user, String body) throws Exception {
        return json.readTree(mvc.perform(as(post(STOCK + "/transfers"), user, body)).andExpect(statusIs(200))
                .andReturn().getResponse().getContentAsString());
    }

    JsonNode act(String user, long id, String action) throws Exception {
        return json.readTree(mvc.perform(as(post(STOCK + "/transfers/" + id + "/" + action), user, "{}"))
                .andExpect(statusIs(200)).andReturn().getResponse().getContentAsString());
    }

    @Test
    void unitsAreInTransitBetweenDispatchAndArrivalAndKeepTheirCost() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRN");

        JsonNode sent = send(OWNER, transferBody(warehouse, main, item, 4, false));
        long id = sent.get("id").asLong();
        assertThat(sent.get("status").asText()).isEqualTo("DISPATCHED");
        assertThat(sent.get("reference").asText()).matches("TRF-\\d{4}-\\d{6}");
        assertThat(sent.get("externalRef").asText()).isEqualTo("WB-1");
        assertThat(sent.get("lines").get(0).get("unitCost").decimalValue()).isEqualByComparingTo("6");
        assertThat(sent.get("totalValue").decimalValue()).isEqualByComparingTo("24");

        // the units left the warehouse and have not arrived: they are in transit, not on hand anywhere
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(6);
        assertThat(onHand(OWNER, main, item)).isZero();
        assertThat(overview(OWNER, warehouse, item).get("stockValue").decimalValue()).isEqualByComparingTo("36");
        JsonNode open = fetch("/me/stock/transfers?status=DISPATCHED&locationId=" + main, OWNER).get("content");
        assertThat(open.toString()).contains("\"id\":" + id);

        assertThat(act(OWNER, id, "receive").get("status").asText()).isEqualTo("RECEIVED");
        assertThat(onHand(OWNER, main, item)).isEqualTo(4);
        assertThat(overview(OWNER, main, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");
        JsonNode in = movements(OWNER, main, item).get(0);
        assertThat(in.get("type").asText()).isEqualTo("TRANSFER_IN");
        assertThat(in.get("sourceType").asText()).isEqualTo("TRANSFER");
        assertThat(in.get("sourceId").asLong()).isEqualTo(id);

        // it cannot arrive twice, and an arrived transfer cannot be cancelled
        mvc.perform(as(post(STOCK + "/transfers/" + id + "/receive"), OWNER, "{}")).andExpect(statusIs(409));
        mvc.perform(as(post(STOCK + "/transfers/" + id + "/cancel"), OWNER, "{}")).andExpect(statusIs(409));
        assertThat(onHand(OWNER, main, item)).isEqualTo(4);
    }

    @Test
    void inTransitUnitsShowOnTheDestinationRowOnceItHasStock() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRT");
        send(OWNER, transferBody(warehouse, main, item, 2, true));  // main now has a row (2 units)
        send(OWNER, transferBody(warehouse, main, item, 3, false)); // 3 more are on the road

        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(2);
        assertThat(row.get("inTransit").asLong()).isEqualTo(3);
    }

    @Test
    void cancellingInTransitReturnsTheUnitsToTheSourceAtTheirCost() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRC");
        long id = send(OWNER, transferBody(warehouse, main, item, 5, false)).get("id").asLong();
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(5);

        assertThat(act(OWNER, id, "cancel").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(10);
        assertThat(overview(OWNER, warehouse, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");
        assertThat(onHand(OWNER, main, item)).isZero();
        mvc.perform(as(post(STOCK + "/transfers/" + id + "/receive"), OWNER, "{}")).andExpect(statusIs(409));
        assertThat(onHand(OWNER, main, item)).isZero();
    }

    @Test
    void theOldOneStepTransferStillWorksAndAMissingFlagMeansImmediate() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRO");
        JsonNode moved = send(OWNER, """
                {"fromLocationId":%d,"toLocationId":%d,"lines":[{"variantId":%d,"quantity":3}]}"""
                .formatted(warehouse, main, item.id()));
        assertThat(moved.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(7);
        assertThat(onHand(OWNER, main, item)).isEqualTo(3);
        // both sides share the batch, so the movements still read as one operation
        assertThat(movements(OWNER, main, item).get(0).get("batchId").asText())
                .isEqualTo(movements(OWNER, warehouse, item).get(0).get("batchId").asText());
    }

    @Test
    void aShortSourceFailsTheWholeTransferAndLeavesNothingBehind() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRS");
        mvc.perform(as(post(STOCK + "/transfers"), OWNER, transferBody(warehouse, main, item, 11, false)))
                .andExpect(statusIs(409));
        mvc.perform(as(post(STOCK + "/transfers"), OWNER, transferBody(warehouse, warehouse, item, 1, true)))
                .andExpect(statusIs(409));
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(10);
        assertThat(onHand(OWNER, main, item)).isZero();
    }

    @Test
    void parallelReceivesOfOneTransferArriveOnce() throws Exception {
        long warehouse = locationIdByCode(OWNER, "WH01");
        long main = defaultLocationId(OWNER);
        Item item = stockedWarehouseItem("TRP");
        long id = send(OWNER, transferBody(warehouse, main, item, 6, false)).get("id").asLong();

        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Callable<Integer>> attempts = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                attempts.add(() -> mvc.perform(as(post(STOCK + "/transfers/" + id + "/receive"), OWNER, "{}"))
                        .andReturn().getResponse().getStatus());
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(attempts)) {
                codes.add(result.get());
            }
            assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
            assertThat(codes).containsOnly(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(onHand(OWNER, main, item)).isEqualTo(6);
        assertThat(onHand(OWNER, warehouse, item)).isEqualTo(4);
    }

    @Test
    void whoMayTransferReceiveAndSeeTheCost() throws Exception {
        long store = locationIdByCode(OWNER, "DT01");
        long main = defaultLocationId(OWNER);
        long warehouse = locationIdByCode(OWNER, "WH01");
        Item item = stockedWarehouseItem("TRW");
        send(OWNER, transferBody(warehouse, store, item, 4, true));

        // staff cannot start a transfer, but may confirm the arrival at their own store
        mvc.perform(as(post(STOCK + "/transfers"), STAFF, transferBody(store, main, item, 1, false)))
                .andExpect(statusIs(403));
        long toStore = send(OWNER, transferBody(warehouse, store, item, 2, false)).get("id").asLong();
        JsonNode arrived = act(STAFF, toStore, "receive");
        assertThat(arrived.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(arrived.get("totalValue").isNull()).isTrue();
        assertThat(arrived.get("lines").get(0).get("unitCost").isNull()).isTrue();
        assertThat(onHand(OWNER, store, item)).isEqualTo(6);

        // ... but not at a location outside their assignment, and only the sender may cancel
        long toMain = send(OWNER, transferBody(warehouse, main, item, 1, false)).get("id").asLong();
        mvc.perform(as(post(STOCK + "/transfers/" + toMain + "/receive"), STAFF, "{}")).andExpect(statusIs(403));
        mvc.perform(as(post(STOCK + "/transfers/" + toMain + "/cancel"), STAFF, "{}")).andExpect(statusIs(403));
        mvc.perform(get(STOCK + "/transfers/" + toMain).header("X-Mock-User", SOLO)).andExpect(statusIs(404));
        assertThat(fetch("/me/stock/transfers", SOLO).get("content")).isEmpty();
    }
}
