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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Transfers under pressure: concurrent senders, repeated receives and cancelling. */
class TransferRulesApiTests extends PortalApiTestSupport {

    private JsonNode send(String user, long from, long to, long productId, String quantity) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/transfers"), user,
                        TransferApiTests.transferBody(from, to, productId, quantity)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void concurrentTransfersNeverTakeMoreThanTheStockHolds() throws Exception {
        long warehouse = branchIdByCode(OWNER, "WH01");
        long store = branchIdByCode(OWNER, "DT01");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, warehouse, product, "10", "1");

        ExecutorService pool = Executors.newFixedThreadPool(6);
        int created = 0;
        int refused = 0;
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> mvc.perform(as(post(BASE + "/me/transfers"), OWNER,
                        TransferApiTests.transferBody(warehouse, store, product, "4"))).andReturn().getResponse().getStatus());
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                int code = result.get();
                if (code == 201) {
                    created++;
                } else {
                    assertThat(code).isEqualTo(409);
                    refused++;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // 10 units: exactly two transfers of 4 fit, the other four are refused
        assertThat(created).isEqualTo(2);
        assertThat(refused).isEqualTo(4);
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("2");
    }

    @Test
    void receivingTwiceCreatesTheLotsOnce() throws Exception {
        long warehouse = branchIdByCode(OWNER, "WH01");
        long store = branchIdByCode(OWNER, "DT01");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, warehouse, product, "6", "1");
        long id = send(OWNER, warehouse, store, product, "6").get("id").asLong();
        for (int i = 0; i < 3; i++) {
            mvc.perform(as(post(BASE + "/me/transfers/" + id + "/receive"), OWNER, "")).andExpect(status().isOk());
        }
        assertThat(onHand(OWNER, store, product)).isEqualByComparingTo("6");
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("0");
    }

    @Test
    void cancellingATransferInTransitGivesTheStockBack() throws Exception {
        long warehouse = branchIdByCode(OWNER, "WH01");
        long store = branchIdByCode(OWNER, "DT01");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, warehouse, product, "8", "1");
        long id = send(OWNER, warehouse, store, product, "5").get("id").asLong();
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("3");

        mvc.perform(as(post(BASE + "/me/transfers/" + id + "/cancel"), OWNER, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("8");
        // a cancelled transfer can never be received, and a received one can never be cancelled
        mvc.perform(as(post(BASE + "/me/transfers/" + id + "/receive"), OWNER, "")).andExpect(status().isConflict());
        long second = send(OWNER, warehouse, store, product, "2").get("id").asLong();
        mvc.perform(as(post(BASE + "/me/transfers/" + second + "/receive"), OWNER, "")).andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/transfers/" + second + "/cancel"), OWNER, "")).andExpect(status().isConflict());
    }
}
