package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Orders under pressure: retries, concurrent buyers, cancelling, and the stock that must always add up. */
class OrderRulesApiTests extends OrderTestSupport {

    @Test
    void sendingTheSameClientReferenceAgainReturnsTheOrderAlreadyPlaced() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        String body = orderBody(company, addressOf(shopper), "double-click", product, "4");

        JsonNode first = order(shopper, body, 201);
        JsonNode again = order(shopper, body, 200);
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("6");
        assertThat(jdbc.queryForObject("select count(*) from sales_order where client_reference = 'double-click' "
                + "and customer_id = (select c.id from customer c join app_user u on u.id = c.user_id where u.email = ?)",
                Integer.class, shopper)).isEqualTo(1);
        // another shopper may use the same key: it is the shopper's own
        String other = shopper();
        order(other, orderBody(company, addressOf(other), "double-click", product, "1"), 201);
    }

    @Test
    void concurrentCopiesOfOneOrderPlaceItOnce() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, product, "20", "1");
        String shopper = shopper();
        String body = orderBody(company, addressOf(shopper), "race", product, "3");

        ExecutorService pool = Executors.newFixedThreadPool(6);
        Set<Long> ids = new HashSet<>();
        int created = 0;
        try {
            List<Callable<String>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> {
                    var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post(ORDERS).header("X-Mock-User", shopper)
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
                            .andReturn().getResponse();
                    return response.getStatus() + ":" + response.getContentAsString();
                });
            }
            for (Future<String> result : pool.invokeAll(calls)) {
                String[] parts = result.get().split(":", 2);
                assertThat(parts[0]).isIn("200", "201");
                if (parts[0].equals("201")) {
                    created++;
                }
                ids.add(json.readTree(parts[1]).get("id").asLong());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(created).isEqualTo(1);
        assertThat(ids).hasSize(1);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("17");
    }

    @Test
    void concurrentBuyersNeverTakeMoreThanTheStockHolds() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, product, "10", "1");
        List<String> shoppers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            shoppers.add(shopper());
        }

        ExecutorService pool = Executors.newFixedThreadPool(6);
        int created = 0;
        int refused = 0;
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (String shopper : shoppers) {
                String body = orderBody(company, addressOf(shopper), null, product, "4");
                calls.add(() -> placeStatus(shopper, body));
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
        // 10 units: exactly two orders of 4 fit, and the 2 units left are not enough for a third
        assertThat(created).isEqualTo(2);
        assertThat(refused).isEqualTo(4);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("2");
    }

    @Test
    void cancellingGivesTheStockBackOnceAndShippedOrdersCannotBeCancelled() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long id = order(shopper, orderBody(company, addressOf(shopper), null, product, "6"), 201).get("id").asLong();
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("4");

        shopperAction(shopper, id, "cancel", 200);
        shopperAction(shopper, id, "cancel", 200);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");
        assertThat(fetch("/me/orders/" + id, OWNER).get("status").asText()).isEqualTo("CANCELLED");
        // the company cancelling an already cancelled order is harmless too
        mvcPost("/me/orders/" + id + "/cancel", OWNER, 200);

        // once something shipped, the stock is gone for good
        long shipped = order(shopper, orderBody(company, addressOf(shopper), null, product, "2"), 201).get("id").asLong();
        jdbc.update("update sales_order set status = 'PARTIALLY_SHIPPED' where id = ?", shipped);
        shopperAction(shopper, shipped, "cancel", 409);
        mvcPost("/me/orders/" + shipped + "/cancel", OWNER, 409);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
    }

    @Test
    void aBranchBeingCountedTakesNoOrdersAndCancellingTheCountReopensIt() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long counted = newBranch(OWNER);
        stockIn(OWNER, counted, product, "10", "1");
        String shopper = shopper();
        long placed = order(shopper, orderBody(company, addressOf(shopper), null, product, "1"), 201).get("id").asLong();

        long countId = startCount(OWNER, counted).get("id").asLong();
        // the only branch holding the product is frozen: the order is refused, and so is cancelling one placed earlier
        order(shopper, orderBody(company, addressOf(shopper), null, product, "1"), 409);
        shopperAction(shopper, placed, "cancel", 409);
        assertThat(onHand(OWNER, counted, product)).isEqualByComparingTo("9");

        mvcPost("/me/stock-counts/" + countId + "/cancel", OWNER, 200);
        order(shopper, orderBody(company, addressOf(shopper), null, product, "1"), 201);
        shopperAction(shopper, placed, "cancel", 200);
        assertThat(onHand(OWNER, counted, product)).isEqualByComparingTo("9");
    }

    @Test
    void aBranchBeingCountedIsSkippedWhenAnotherBranchCanSupplyTheOrder() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long frozen = newBranch(OWNER);
        long open = newBranch(OWNER);
        stockIn(OWNER, frozen, product, "10", "1");
        stockIn(OWNER, open, product, "10", "1");
        long countId = startCount(OWNER, frozen).get("id").asLong();
        String shopper = shopper();

        long id = order(shopper, orderBody(company, addressOf(shopper), null, product, "3"), 201).get("id").asLong();
        assertThat(fetch("/me/orders/" + id, OWNER).get("branchId").asLong()).isEqualTo(open);
        assertThat(onHand(OWNER, frozen, product)).isEqualByComparingTo("10");
        assertThat(onHand(OWNER, open, product)).isEqualByComparingTo("7");
        mvcPost("/me/stock-counts/" + countId + "/cancel", OWNER, 200);
    }

    @Test
    void aCountIncludesReservedStockWithoutChangingAvailability() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        order(shopper, orderBody(company, addressOf(shopper), null, product, "4"), 201);

        long countId = startCount(OWNER, branch).get("id").asLong();
        JsonNode count = fetch("/me/stock-counts/" + countId, OWNER);
        assertThat(count.get("items").get(0).get("systemQuantity").decimalValue()).isEqualByComparingTo("10");
        recordCount(OWNER, countId, countedBody(product, "10"));
        balanceCount(OWNER, countId);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("6");
    }

    private void mvcPost(String path, String user, int expected) throws Exception {
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE + path), user, ""))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(expected));
    }

}
