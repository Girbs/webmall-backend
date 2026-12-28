package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payments the company records against an order: never above what is owed, never deleted, never twice by accident. */
class PaymentApiTests extends OrderTestSupport {

    private static String payBody(String method, String amount, String clientReference) {
        return "{\"method\":\"" + method + "\",\"amount\":" + amount
                + (clientReference == null ? "" : ",\"clientReference\":\"" + clientReference + "\"") + "}";
    }

    private int payStatus(String user, long orderId, String body) throws Exception {
        return mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/payments"), user, body))
                .andReturn().getResponse().getStatus();
    }

    private JsonNode pay(String user, long orderId, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/payments"), user, body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString());
    }

    /** An order of 20 units at 5.00 in a brand new branch; the demo company's tax settings are not touched. */
    private long orderOf100(String shopper) throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "50", "1");
        return order(shopper, orderBody(companyId(OWNER), addressOf(shopper), null, product, "20"), 201).get("id").asLong();
    }

    private BigDecimal total(long orderId) throws Exception {
        return fetch("/me/orders/" + orderId, OWNER).get("total").decimalValue();
    }

    @Test
    void paymentsAddUpToTheTotalAndNeverBeyondIt() throws Exception {
        String shopper = shopper();
        long id = orderOf100(shopper);
        BigDecimal total = total(id);

        JsonNode first = pay(OWNER, id, payBody("CASH", "40", null), 201);
        assertThat(first.get("reference").asText()).startsWith("PAY-");
        assertThat(first.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(first.get("currency").asText()).isEqualTo("CAD");
        pay(OWNER, id, payBody("CARD", total.subtract(BigDecimal.valueOf(40)).toPlainString(), null), 201);
        // fully paid: one more cent is refused
        assertThat(payStatus(OWNER, id, payBody("CASH", "0.01", null))).isEqualTo(409);
        assertThat(payStatus(OWNER, id, payBody("CASH", "0", null))).isEqualTo(400);
        assertThat(payStatus(OWNER, id, payBody("CASH", "-5", null))).isEqualTo(400);
        assertThat(payStatus(OWNER, id, payBody("BITCOIN", "5", null))).isEqualTo(400);

        // voiding frees what was owed again, and a voided payment stays for history
        mvc.perform(as(post(BASE + "/me/payments/" + first.get("id").asLong() + "/void"), OWNER, ""))
                .andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/payments/" + first.get("id").asLong() + "/void"), OWNER, ""))
                .andExpect(status().isOk());
        assertThat(fetch("/me/payments/" + first.get("id").asLong(), OWNER).get("status").asText()).isEqualTo("VOIDED");
        JsonNode summary = fetch("/me/payments/summary?days=30&branchId=" + first.get("branchId").asLong(), OWNER).get(0);
        assertThat(summary.get("collected").decimalValue()).isEqualByComparingTo(total.subtract(BigDecimal.valueOf(40)));
        assertThat(summary.get("voidedAmount").decimalValue()).isEqualByComparingTo("40");
        var dashboard = fetch("/me/dashboard?branchId=" + first.get("branchId").asLong(), OWNER);
        assertThat(dashboard.at("/outstanding/0/amount").decimalValue()).isEqualByComparingTo("40");
        assertThat(dashboard.at("/sales/0/count").asLong()).isEqualTo(1);
        var otherCompany = fetch("/me/dashboard?branchId=" + first.get("branchId").asLong(), SOLO);
        assertThat(otherCompany.get("sales").size()).isZero();
        assertThat(otherCompany.get("outstanding").size()).isZero();
        assertThat(otherCompany.get("dispatch").asLong()).isZero();
        assertThat(otherCompany.get("recent").size()).isZero();
        assertThat(otherCompany.get("leaders").size()).isZero();
        assertThat(dashboard.get("recent").findValuesAsText("reference")).doesNotContain(first.get("reference").asText());
        assertThat(dashboard.get("leaders").size()).isPositive();
        assertThat(dashboard.get("paid").size()).isZero();
        assertThat(dashboard.get("dispatch").asLong()).isEqualTo(1);
        assertThat(fetch("/me/orders?unpaid=true", OWNER).get(0).get("id").asLong()).isEqualTo(id);
        var sales = fetch("/me/orders/summary?days=30&branchId=" + first.get("branchId").asLong(), OWNER).get(0);
        assertThat(sales.get("outstanding").decimalValue()).isEqualByComparingTo("40");
        assertThat(sales.get("orderValue").decimalValue()).isEqualByComparingTo(total);
        assertThat(sales.get("collected").decimalValue()).isEqualByComparingTo(total.subtract(BigDecimal.valueOf(40)));
        pay(OWNER, id, payBody("CASH", "40", null), 201);
        var settled = fetch("/me/dashboard?period=today&branchId=" + first.get("branchId").asLong(), OWNER);
        assertThat(settled.at("/paid/0/daily/0").decimalValue()).isEqualByComparingTo(total);
        assertThat(dashboard.at("/pipeline/unpaidReserved").asLong()).isOne();
        assertThat(settled.at("/pipeline/unpaid").asLong()).isZero();
        var net = total.subtract(fetch("/me/orders/" + id, OWNER).get("taxTotal").decimalValue());
        assertThat(settled.at("/paid/0/channels/Marketplace").decimalValue()).isEqualByComparingTo(net);
        assertThat(settled.at("/paid/0/net/0").decimalValue()).isEqualByComparingTo(net);
        assertThat(settled.at("/paid/0/profit/0").decimalValue()).isEqualByComparingTo(net.subtract(BigDecimal.valueOf(20)));
        assertThat(settled.at("/paid/0/count").asLong()).isOne();
        assertThat(settled.at("/sales/0/count").asLong()).isEqualTo(2);
        assertThat(settled.get("outstanding").size()).isZero();
        assertThat(payStatus(OWNER, id, payBody("CASH", "0.01", null))).isEqualTo(409);
    }

    @Test
    void theSameClientReferenceRecordsTheMoneyOnce() throws Exception {
        String shopper = shopper();
        long id = orderOf100(shopper);
        JsonNode first = pay(OWNER, id, payBody("CASH", "30", "till-7"), 201);
        JsonNode again = pay(OWNER, id, payBody("CASH", "30", "till-7"), 200);
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(jdbc.queryForObject("select count(*) from payment where order_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void concurrentPaymentsNeverAddUpToMoreThanTheOrderTotal() throws Exception {
        String shopper = shopper();
        long id = orderOf100(shopper);
        BigDecimal total = total(id);
        BigDecimal part = total.divide(BigDecimal.valueOf(2), 2, java.math.RoundingMode.DOWN);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        int recorded = 0;
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> payStatus(OWNER, id, payBody("CASH", part.toPlainString(), null)));
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                int code = result.get();
                if (code == 201) {
                    recorded++;
                } else {
                    assertThat(code).isEqualTo(409);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // total / 2 (rounded down) fits twice, and the remainder (if any) is smaller than a part: never 3 payments
        assertThat(recorded).isEqualTo(2);
        BigDecimal received = jdbc.queryForObject("select coalesce(sum(amount), 0) from payment where order_id = ? "
                + "and status = 'RECEIVED'", BigDecimal.class, id);
        assertThat(received).isLessThanOrEqualTo(total);
    }
}
