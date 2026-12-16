package com.webmall.portal;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Two people acting on the same order, or on the same last units, at once. */
class OrderConcurrencyTests extends OrderApiTestSupport {

    @Test
    void parallelConfirmationsOfOneOrderReserveItOnce() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORT", main, 10);
        long id = placeOrder(OWNER, orderBody(main, false, orderLine(item, 3))).get("id").asLong();
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            attempts.add(() -> mvc.perform(as(post(ORDERS + "/" + id + "/confirm"), OWNER, "{}"))
                    .andReturn().getResponse().getStatus());
        }
        List<Integer> codes = runAll(attempts);
        assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
        assertThat(codes).containsOnly(200, 409);
        assertThat(reserved(main, item)).isEqualTo(3);
    }

    @Test
    void ordersCompetingForTheLastUnitsNeverReserveMoreThanExists() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORU", main, 5);
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            long id = placeOrder(OWNER, orderBody(main, false, orderLine(item, 2))).get("id").asLong();
            attempts.add(() -> mvc.perform(as(post(ORDERS + "/" + id + "/confirm"), OWNER, "{}"))
                    .andReturn().getResponse().getStatus());
        }
        List<Integer> codes = runAll(attempts);
        assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(2);
        assertThat(codes).containsOnly(200, 409);
        assertThat(reserved(main, item)).isEqualTo(4);
        assertThat(onHand(OWNER, main, item)).isEqualTo(5);
    }

    @Test
    void aCompletionAndACancellationRacingLeaveStockConsistent() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORV", main, 6);
        long id = placeOrder(OWNER, orderBody(main, true, orderLine(item, 4))).get("id").asLong();
        List<Callable<Integer>> attempts = List.of(
                () -> mvc.perform(as(post(ORDERS + "/" + id + "/complete"), OWNER, "{}"))
                        .andReturn().getResponse().getStatus(),
                () -> mvc.perform(as(post(ORDERS + "/" + id + "/cancel"), OWNER, "{\"reason\":\"Race\"}"))
                        .andReturn().getResponse().getStatus());
        List<Integer> codes = runAll(attempts);
        assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
        String status = fetch("/me/orders/" + id, OWNER).get("status").asText();
        assertThat(reserved(main, item)).isZero();
        assertThat(onHand(OWNER, main, item)).isEqualTo(status.equals("COMPLETED") ? 2 : 6);
    }

    private List<Integer> runAll(List<Callable<Integer>> attempts) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(attempts.size());
        try {
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(attempts)) {
                codes.add(result.get());
            }
            return codes;
        } finally {
            pool.shutdownNow();
        }
    }
}
