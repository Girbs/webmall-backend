package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import com.webmall.rewards.Rewards;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A full refund is recorded even when the first-purchase bonus was spent; the bonus shortfall is flagged (audit F-08). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:refundbonus;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class RefundBonusShortfallTests extends OrderTestSupport {
    @MockBean RecoveryMail mail;
    @Autowired Rewards rewards;

    @Test
    void aFullRefundIsRecordedAfterTheFirstPurchaseBonusWasSpent() throws Exception {
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        String currency = fetch("/me", OWNER).get("currency").asText();
        rewards.configure(actor, new Rewards.Setting(UUID.randomUUID(), "Welcome bonus", "FIRST_PURCHASE", currency, 50,
                BigDecimal.ZERO, BigDecimal.ZERO, null, false, true, 1,
                Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.MILLIS), null, null, null));
        long product = pricedProduct(OWNER, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
        String shopper = shopper();
        long buyer = jdbc.queryForObject("select id from app_user where email=?", Long.class, shopper);
        jdbc.update("update customer set verified_at=current_timestamp where user_id=?", buyer);

        var order = order(shopper, orderBody(companyId(OWNER), addressOf(shopper), null, product, "1"), 201);
        long id = order.get("id").asLong();
        BigDecimal total = order.get("total").decimalValue();
        jdbc.update("update sales_order set stage='COMPLETED' where id=?", id);
        long receipt = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), OWNER,
                "{\"method\":\"CASH\",\"amount\":" + total.toPlainString() + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        long earned = rewards.wallet(buyer).balance();
        assertThat(jdbc.queryForObject("select count(*) from reward_entry where order_id=? and reason='FIRST_PURCHASE'",
                Long.class, id)).as("the bonus was granted").isOne();

        // The customer spends the lot, bonus included, before the goods come back.
        rewards.adjust(actor, new Rewards.Adjustment(UUID.randomUUID(), shopper, -earned, "Spent elsewhere"));
        assertThat(rewards.wallet(buyer).balance()).isZero();

        long line = jdbc.queryForObject("select id from order_line where order_id=?", Long.class, id);
        String body = "{\"key\":\"bonus\",\"lineId\":" + line + ",\"amount\":" + total.toPlainString() + ",\"reason\":\"Returned\"}";
        mvc.perform(as(post(BASE + "/me/payments/" + receipt + "/refunds"), OWNER, body)).andExpect(status().isOk());

        assertThat(rewards.wallet(buyer).balance()).as("the balance never goes below zero").isZero();
        assertThat(jdbc.queryForObject("select count(*) from reward_transaction where order_id=? and payment_id is not null",
                Long.class, id)).as("the refund is on record").isOne();
        var flagged = jdbc.queryForList("select details,company_id from platform_audit where action=? and details like ?",
                "Points shortfall on refund", "order #" + id + " %bonus points%");
        assertThat(flagged).hasSize(1);
        assertThat(flagged.get(0).get("details").toString()).contains("50 bonus points");
        assertThat(((Number) flagged.get(0).get("company_id")).longValue()).isEqualTo(companyId(OWNER));

        mvc.perform(as(post(BASE + "/me/payments/" + receipt + "/refunds"), OWNER, body)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from platform_audit where action=? and details like ?", Long.class,
                "Points shortfall on refund", "order #" + id + " %bonus points%")).as("a repeat adds nothing").isOne();
    }
}
