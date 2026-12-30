package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import com.webmall.rewards.PlatformRewards;
import com.webmall.rewards.RewardService;
import com.webmall.rewards.Rewards;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What Webmall owes a merchant after returns (F-01). Runs on H2, or on PostgreSQL when SPRING_DATASOURCE_URL is set. */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:rewardsettlement;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class RewardSettlementTests extends OrderTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers";
    private static final org.assertj.core.data.Offset<BigDecimal> TOLERANCE =
            org.assertj.core.data.Offset.offset(new BigDecimal("0.001"));
    @MockBean RecoveryMail mail;
    @Autowired Rewards rewards;
    @Autowired RewardService campaigns;
    @Autowired PlatformRewards platform;
    @PersistenceContext EntityManager em;

    /** Funding Webmall still stands behind in one currency, as the platform overview reports it. */
    private BigDecimal overviewFunding(String currency) {
        return platform.overview().platformFunding().stream().filter(m -> m.currency().equals(currency))
                .map(PlatformRewards.Money::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What the merchant's own reconciliation table shows as Webmall funding still standing. */
    private BigDecimal merchantFunding(String currency) throws Exception {
        return campaigns.report(companyId(OWNER)).settlements().stream().filter(s -> s.currency().equals(currency))
                .map(RewardService.Settlement::committedFunding).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The same figure as the rewards report shows it. */
    private BigDecimal reportFunding(String currency) {
        return rewards.report().funding().stream().filter(row -> currency.equals(row.get("currency")))
                .map(row -> new BigDecimal(row.get("committed").toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String sellerKey(long product) throws Exception {
        var found = mvc.perform(get("/webmall/api/v1/marketplace/products/" + product)).andExpect(status().isOk()).andReturn();
        return json.readTree(found.getResponse().getContentAsString()).get("slug").asText();
    }

    private BigDecimal figure(String column, long order) {
        return jdbc.queryForObject("select " + column + " from reward_reconciliation where order_id=?", BigDecimal.class, order);
    }

    private void refund(long receipt, long line, String key, BigDecimal amount) throws Exception {
        mvc.perform(as(post(BASE + "/me/payments/" + receipt + "/refunds"), OWNER,
                "{\"key\":\"" + key + "\",\"lineId\":" + line + ",\"amount\":" + amount.toPlainString() + ",\"reason\":\"Returned\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @Transactional
    void aRefundReversesTheWebmallShareInProportion() throws Exception {
        long product = pricedProduct(OWNER, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
        String user = shopper();
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        String currency = fetch("/me", OWNER).get("currency").asText();
        campaigns.create(null, actor, new RewardService.Create("Webmall ten", null, null, null, currency,
                BigDecimal.TEN, Instant.EPOCH, null, true, 1, "PHYSICAL", null));
        BigDecimal overviewBefore = overviewFunding(currency);
        BigDecimal reportBefore = reportFunding(currency);
        BigDecimal merchantBefore = merchantFunding(currency);
        String code = "SETTLE-" + System.nanoTime();
        rewards.publish(new Rewards.Rule(code, "PROMOTION", currency, Instant.now().minusSeconds(60), null, 0,
                new BigDecimal("5"), BigDecimal.ZERO, null, false, true, 5, "Five off", code, "operator", "ONLINE"));
        String basket = """
                {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":1}]}
                """.formatted(sellerKey(product), addressOf(user), product);
        var quote = json.readTree(mvc.perform(as(post(AUTH + "/me/orders/quote"), user, basket))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String checkout = """
                {"orders":[{"basket":%s,"clientReference":"settle-reversal","currency":"%s","total":%s}],
                 "codes":["%s"],"approved":{"%s":5}}
                """.formatted(basket, currency, quote.get("total"), code, code);
        var order = json.readTree(mvc.perform(as(post(AUTH + "/me/orders/promotions"), user, checkout))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/placed/0");
        long id = order.get("id").asLong();
        BigDecimal total = order.get("total").decimalValue();
        long receipt = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), OWNER,
                "{\"method\":\"CASH\",\"amount\":" + total.toPlainString() + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        em.flush();
        em.clear();
        jdbc.update("update sales_order set stage='COMPLETED' where id=?", id);
        long line = jdbc.queryForObject("select id from order_line where order_id=?", Long.class, id);

        BigDecimal entitlement = figure("merchant_entitlement", id);
        assertThat(figure("platform_funding", id)).isEqualByComparingTo("15");
        assertThat(figure("net_entitlement", id)).isEqualByComparingTo(entitlement);
        assertThat(figure("committed_funding", id)).isEqualByComparingTo("15");

        BigDecimal half = total.divide(BigDecimal.valueOf(2), 4, RoundingMode.DOWN);
        refund(receipt, line, "half", half);
        refund(receipt, line, "half", half);
        assertThat(figure("net_entitlement", id)).isCloseTo(entitlement.divide(BigDecimal.valueOf(2)), TOLERANCE);
        assertThat(figure("committed_funding", id)).isCloseTo(new BigDecimal("7.5"), TOLERANCE);
        assertThat(overviewFunding(currency).subtract(overviewBefore)).isCloseTo(new BigDecimal("7.5"), TOLERANCE);
        assertThat(reportFunding(currency).subtract(reportBefore)).isCloseTo(new BigDecimal("7.5"), TOLERANCE);
        assertThat(merchantFunding(currency).subtract(merchantBefore)).isCloseTo(new BigDecimal("7.5"), TOLERANCE);

        refund(receipt, line, "rest", total.subtract(half));
        assertThat(figure("net_entitlement", id)).isCloseTo(BigDecimal.ZERO, TOLERANCE);
        assertThat(figure("committed_funding", id)).isCloseTo(BigDecimal.ZERO, TOLERANCE);
        assertThat(overviewFunding(currency).subtract(overviewBefore)).isCloseTo(BigDecimal.ZERO, TOLERANCE);
        assertThat(reportFunding(currency).subtract(reportBefore)).isCloseTo(BigDecimal.ZERO, TOLERANCE);
        assertThat(merchantFunding(currency).subtract(merchantBefore)).isCloseTo(BigDecimal.ZERO, TOLERANCE);
    }
}
