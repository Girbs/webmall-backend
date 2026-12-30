package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import com.webmall.rewards.Rewards;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A discount over several sellers is shared in proportion to each order's total (audit F-10). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:discountsplit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class DiscountSplitTests extends OrderTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers";
    @MockBean RecoveryMail mail;
    @Autowired Rewards rewards;

    private String sellerKey(long product) throws Exception {
        var found = mvc.perform(get("/webmall/api/v1/marketplace/products/" + product)).andExpect(status().isOk()).andReturn();
        return json.readTree(found.getResponse().getContentAsString()).get("slug").asText();
    }

    private String checkout(String user, long[] products, String[] references, String code, String amount) throws Exception {
        var batch = json.createObjectNode();
        var orders = batch.putArray("orders");
        for (int i = 0; i < products.length; i++) {
            var entry = orders.addObject().put("clientReference", references[i]);
            var basket = entry.putObject("basket").put("merchant", sellerKey(products[i])).put("addressId", addressOf(user));
            basket.putArray("lines").addObject().put("productId", products[i]).put("quantity", 1);
            var quote = json.readTree(mvc.perform(as(post(AUTH + "/me/orders/quote"), user, basket.toString()))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            entry.put("currency", quote.path("currency").asText()).put("total", quote.path("total").decimalValue());
        }
        batch.putArray("codes").add(code);
        batch.putObject("approved").put(code, new BigDecimal(amount));
        return mvc.perform(as(post(AUTH + "/me/orders/promotions"), user, batch.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void aCouponOverTwoSellersIsSharedInProportionToTheirOrders() throws Exception {
        onboard("""
                {"legalName":"Split Test Ltd","displayName":"Split Shop","merchantType":"ENTERPRISE",
                 "businessCategory":"RETAIL","email":"split-shop@example.org","country":"CA",
                 "currency":"CAD","timezone":"America/Toronto","sellsOnline":true,"sellsInStore":true,
                 "offersServices":false,"ownerFullName":"Split Owner","ownerEmail":"split-owner@example.org"}
                """);
        String other = "split-owner@example.org";
        long first = pricedProduct(OWNER, "UNIT", "100");
        long second = pricedProduct(other, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), first, "3", "2");
        stockIn(other, defaultBranchId(other), second, "3", "2");
        String currency = fetch("/me", OWNER).get("currency").asText();
        String code = "SPLIT-" + System.nanoTime();
        rewards.publish(new Rewards.Rule(code, "PROMOTION", currency, Instant.now().minusSeconds(60), null, 0,
                new BigDecimal("50"), BigDecimal.ZERO, null, false, true, 5, "Fifty off", code, "operator", "ONLINE"));
        String user = shopper();

        var placed = json.readTree(checkout(user, new long[]{first, second}, new String[]{"share-a", "share-b"}, code, "50"))
                .path("placed");
        assertThat(placed).hasSize(2);
        // What each order was discounted by: what it would have cost, less what it now costs.
        var discounts = new BigDecimal[2];
        for (int i = 0; i < 2; i++) {
            var order = placed.get(i);
            BigDecimal before = jdbc.queryForObject("select sum(l.line_total) from order_line l where l.order_id=?",
                    BigDecimal.class, order.get("id").asLong());
            BigDecimal tax = jdbc.queryForObject("select tax_total from sales_order where id=?", BigDecimal.class,
                    order.get("id").asLong());
            discounts[i] = before.add(tax).subtract(order.get("total").decimalValue());
        }
        assertThat(discounts[0].add(discounts[1])).isEqualByComparingTo("50");
        assertThat(discounts[0]).as("first seller").isBetween(new BigDecimal("24.00"), new BigDecimal("26.00"));
        assertThat(discounts[1]).as("second seller").isBetween(new BigDecimal("24.00"), new BigDecimal("26.00"));
        assertThat(jdbc.queryForObject("select sum(contribution) from reward_redemption where code=?", BigDecimal.class, code)
                .setScale(4, RoundingMode.HALF_UP)).isEqualByComparingTo("50");
    }
}
