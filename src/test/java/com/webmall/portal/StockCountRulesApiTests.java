package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Counts under pressure (repeated and concurrent requests) and the limits of who may count and balance what. */
class StockCountRulesApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private int status(String method, String path, String user, String body) throws Exception {
        var builder = switch (method) {
            case "PUT" -> put(BASE + path);
            case "GET" -> get(BASE + path);
            default -> post(BASE + path);
        };
        return mvc.perform(as(builder, user, body)).andReturn().getResponse().getStatus();
    }

    @Test
    void balancingTwiceWritesTheAdjustmentOnce() throws Exception {
        long branch = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, product, "10", "1");
        long countId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, countId, countedBody(product, "7"));

        JsonNode first = balanceCount(OWNER, countId);
        JsonNode second = balanceCount(OWNER, countId);
        assertThat(second.get("adjustment").get("id").asLong()).isEqualTo(first.get("adjustment").get("id").asLong());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("select count(*) from stock_adjustment where stock_count_id = ?", Integer.class,
                countId)).isEqualTo(1);
    }

    @Test
    void concurrentBalancesWriteOneAdjustmentAndTakeTheStockOnce() throws Exception {
        long branch = newBranch(OWNER);
        long shortProduct = newProduct(OWNER, "UNIT");
        long extraProduct = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, shortProduct, "10", "1");
        stockIn(OWNER, branch, extraProduct, "10", "1");
        long countId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, countId, "{\"items\":[{\"productId\":" + shortProduct + ",\"countedQuantity\":6},"
                + "{\"productId\":" + extraProduct + ",\"countedQuantity\":12}]}");

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> status("POST", "/me/stock-counts/" + countId + "/balance", OWNER, ""));
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from stock_adjustment where stock_count_id = ?", Integer.class,
                countId)).isEqualTo(1);
        // the shortage was taken once (10 - 4) and the surplus created once (10 + 2)
        assertThat(onHand(OWNER, branch, shortProduct)).isEqualByComparingTo("6");
        assertThat(onHand(OWNER, branch, extraProduct)).isEqualByComparingTo("12");
    }

    @Test
    void onlyOneCountCanBeStartedPerBranchEvenWhenRequestsRace() throws Exception {
        long branch = newBranch(OWNER);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        int created = 0;
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                calls.add(() -> status("POST", "/me/stock-counts", OWNER, "{\"branchId\":" + branch + "}"));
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
        assertThat(created).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from stock_count where branch_id = ? and status = 'OPEN'",
                Integer.class, branch)).isEqualTo(1);
    }
}
