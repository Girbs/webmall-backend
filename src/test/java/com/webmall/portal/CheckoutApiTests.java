package com.webmall.portal;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CheckoutApiTests extends OrderTestSupport {
    @Test
    void checkoutCannotUseStockFromAnotherBranchOrExceedRemainingAvailability() throws Exception {
        long branch = newBranch(OWNER);
        long other = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "1", "2");
        stockIn(OWNER, other, product, "10", "2");
        String lines = """
                "branchId":%d,"lines":[{"productId":%d,"quantity":2}]
                """.formatted(branch, product);
        mvc.perform(as(post(BASE + "/me/orders/quote"), OWNER, "{" + lines + "}"))
                .andExpect(status().isConflict());
        String checkout = """
                {"key":"too-many","method":"CASH","amount":10,"currency":"CAD",%s}
                """.formatted(lines);
        mvc.perform(as(post(BASE + "/me/orders/checkout"), OWNER, checkout)).andExpect(status().isConflict());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("1");
        assertThat(onHand(OWNER, other, product)).isEqualByComparingTo("10");
    }

    @Test
    void checkoutValidatesTotalAndRecordsOnePaymentAndHandoverOnRetry() throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "10", "2");
        String url = BASE + "/me/orders/checkout";
        String body = """
                {"branchId":%d,"key":"counter-1","method":"CASH","amount":%s,"currency":"CAD",
                 "lines":[{"productId":%d,"quantity":2}]}
                """;
        mvc.perform(as(post(url), OWNER, body.formatted(branch, "1", product))).andExpect(status().isConflict());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");
        var company = fetch("/me", OWNER);
        var amount = java.math.BigDecimal.TEN;
        if (!company.path("pricesIncludeTax").asBoolean()) {
            // An order total is in whole cents (audit F-09), so 10 plus 14.975% tax is 11.50, not 11.4975.
            amount = amount.add(company.path("defaultTaxRate").decimalValue().movePointLeft(1))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
        }
        String cart = """
                {"branchId":%d,"lines":[{"productId":%d,"quantity":2}]}
                """.formatted(branch, product);
        mvc.perform(as(post(BASE + "/me/orders/quote"), STAFF, cart)).andExpect(status().isForbidden());
        mvc.perform(as(post(url), STAFF, body.formatted(branch, amount, product))).andExpect(status().isForbidden());
        var quote = mvc.perform(as(post(BASE + "/me/orders/quote"), OWNER, cart)).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(quote.getResponse().getContentAsString()).get("total").decimalValue()).isEqualByComparingTo(amount);
        String request = body.formatted(branch, amount, product);
        for (int attempt = 0; attempt < 2; attempt++) {
            var result = mvc.perform(as(post(url), OWNER, request)).andExpect(status().isOk()).andReturn();
            var order = json.readTree(result.getResponse().getContentAsString());
            assertThat(order.path("status").asText()).isEqualTo("SHIPPED");
            assertThat(order.path("customer").isNull()).isTrue();
            long id = order.get("id").asLong();
            assertThat(jdbc.queryForObject("select count(*) from payment where order_id = ?", Integer.class, id)).isOne();
            assertThat(jdbc.queryForObject("select status from shipment where order_id = ?", String.class, id)).isEqualTo("DELIVERED");
        }
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
        var report = fetch("/me/orders/summary?days=7&branchId=" + branch, OWNER).get(0);
        assertThat(report.get("orderValue").decimalValue()).isEqualByComparingTo(amount);
        assertThat(report.get("shipped").asInt()).isOne();
        assertThat(report.get("dailyOrderValue").get(6).decimalValue()).isEqualByComparingTo(amount);
        assertThat(fetch("/me/orders/summary", OWNER).size()).isPositive();
        var stock = fetch("/me/inventory/summary?branchId=" + branch, OWNER).get(0);
        assertThat(stock.get("physicalValue").decimalValue()).isEqualByComparingTo("16");
        assertThat(stock.get("expectedRevenue").decimalValue()).isEqualByComparingTo("40");
    }
}
