package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.identity.service.RecoveryMail;
import com.webmall.rewards.RewardService;
import com.webmall.rewards.Rewards;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Order totals, discounts and payments use the currency's minor unit, so a displayed amount can be paid (audit F-09). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:minorunits;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class MinorUnitTests extends OrderTestSupport {
    @MockBean RecoveryMail mail;
    @Autowired Rewards rewards;
    @Autowired RewardService campaigns;
    private static int sequence;

    /** A new company whose prices exclude tax at the given rate; returns {owner, companyId}. */
    private String[] newCompany(String currency, String taxRate) throws Exception {
        int n = ++sequence + (int) (System.nanoTime() % 100000);
        String owner = "minor" + n + "@orders.test";
        String body = "{\"legalName\":\"Minor " + n + " Ltd\",\"displayName\":\"Minor " + n + "\",\"merchantType\":\"ENTERPRISE\","
                + "\"businessCategory\":\"RETAIL\",\"email\":\"minor" + n + "@orders.test\",\"country\":\"CA\","
                + "\"currency\":\"" + currency + "\",\"timezone\":\"America/Toronto\",\"sellsOnline\":true,\"sellsInStore\":false,"
                + "\"offersServices\":false,\"ownerFullName\":\"Mina Minor\",\"ownerEmail\":\"" + owner + "\"}";
        onboard(body);
        JsonNode company = fetch("/me", owner);
        String update = "{\"legalName\":\"Minor " + n + " Ltd\",\"displayName\":\"Minor " + n + "\",\"businessCategory\":\"RETAIL\","
                + "\"email\":\"minor" + n + "@orders.test\",\"currency\":\"" + currency + "\",\"timezone\":\"America/Toronto\","
                + "\"pricesIncludeTax\":false,\"defaultTaxRate\":" + taxRate
                + ",\"sellsOnline\":true,\"sellsInStore\":false,\"offersServices\":false,\"storefrontPublished\":false,"
                + "\"version\":" + company.get("version").asLong() + "}";
        mvc.perform(as(put(BASE + "/me"), owner, update)).andExpect(status().isOk());
        return new String[]{owner, String.valueOf(company.get("id").asLong())};
    }

    private JsonNode placed(String[] company, String price, String quantity) throws Exception {
        long product = pricedProduct(company[0], "UNIT", price);
        stockIn(company[0], defaultBranchId(company[0]), product, "20", "1");
        String shopper = shopper();
        return order(shopper, orderBody(Long.parseLong(company[1]), addressOf(shopper), null, product, quantity), 201);
    }

    private static void assertCents(BigDecimal amount) {
        assertThat(amount.stripTrailingZeros().scale()).as(amount + " has more than two decimals").isLessThanOrEqualTo(2);
    }

    private int pay(String owner, long order, String amount) throws Exception {
        return mvc.perform(as(post(BASE + "/me/orders/" + order + "/payments"), owner,
                "{\"method\":\"CASH\",\"amount\":" + amount + "}")).andReturn().getResponse().getStatus();
    }

    @Test
    void anOrderTotalIsInWholeCentsAndTheDisplayedAmountCanBePaid() throws Exception {
        var company = newCompany("CAD", "5");
        // 3 x 33.33 = 99.99, and 5% of that is 4.9995.
        var order = placed(company, "33.33", "3");
        assertThat(order.get("subtotal").decimalValue()).isEqualByComparingTo("99.99");
        assertThat(order.get("taxTotal").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("104.99");
        assertCents(order.get("taxTotal").decimalValue());
        assertCents(order.get("total").decimalValue());

        long id = order.get("id").asLong();
        assertThat(pay(company[0], id, "104.99")).isEqualTo(201);
        assertThat(pay(company[0], id, "0.01")).as("nothing is left to pay").isEqualTo(409);
    }

    @Test
    void aPaymentCannotCarryFractionsOfTheMinorUnit() throws Exception {
        var company = newCompany("CAD", "0");
        var order = placed(company, "40", "1");
        long id = order.get("id").asLong();
        assertThat(pay(company[0], id, "10.005")).isEqualTo(409);
        assertThat(pay(company[0], id, "10.00")).isEqualTo(201);
    }

    @Test
    void aRefundCannotCarryFractionsOfTheMinorUnit() throws Exception {
        var company = newCompany("CAD", "0");
        var order = placed(company, "40", "1");
        long id = order.get("id").asLong();
        long receipt = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), company[0],
                "{\"method\":\"CASH\",\"amount\":40}")).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString()).get("id").asLong();
        jdbc.update("update sales_order set stage='COMPLETED' where id=?", id);
        long line = jdbc.queryForObject("select id from order_line where order_id=?", Long.class, id);
        String sub = "{\"key\":\"sub\",\"lineId\":" + line + ",\"amount\":10.005,\"reason\":\"Returned\"}";
        mvc.perform(as(post(BASE + "/me/payments/" + receipt + "/refunds"), company[0], sub)).andExpect(status().isConflict());
        String whole = "{\"key\":\"whole\",\"lineId\":" + line + ",\"amount\":10.00,\"reason\":\"Returned\"}";
        mvc.perform(as(post(BASE + "/me/payments/" + receipt + "/refunds"), company[0], whole)).andExpect(status().isOk());
    }

    @Test
    void aWebmallCampaignSavingIsRoundedToTheCent() throws Exception {
        var company = newCompany("USD", "5");
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, company[0]);
        campaigns.create(null, actor, new RewardService.Create("Fifteen", null, null, null, "USD",
                new BigDecimal("15"), Instant.EPOCH, null, true, 1, "PHYSICAL", null));
        // Line 99.99, tax 4.9995 -> 5.00, 15% of 99.99 = 14.9985 -> 15.00.
        var order = placed(company, "99.99", "1");
        assertThat(order.get("taxTotal").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("89.99");
        assertCents(order.get("total").decimalValue());
    }

    @Test
    void aPercentageCodeDiscountIsRoundedToTheCent() {
        String code = "MINOR-" + System.nanoTime();
        rewards.publish(new Rewards.Rule(code, "PROMOTION", "CAD", Instant.now().minusSeconds(60), null, 0,
                new BigDecimal("15"), BigDecimal.ZERO, new BigDecimal("50"), true, true, 5, "Fifteen percent", code,
                "operator", "ONLINE"));
        var discount = rewards.price(-1L, List.of(code), "CAD", new BigDecimal("99.99"), "ONLINE").get(code);
        assertThat(discount).isEqualByComparingTo("15.00");
        assertCents(discount);
    }
}

