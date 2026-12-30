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
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A refund is recorded even when the customer has already spent the points it earned; the shortfall is flagged (audit F-08). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:refundshortfall;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class RefundShortfallTests extends OrderTestSupport {
    @MockBean RecoveryMail mail;
    @Autowired Rewards rewards;

    private static boolean ruleConfigured;

    private record Sale(String shopper, long buyer, long id, long receipt, long line, BigDecimal total, long earned) {}

    // A completed, fully paid order that has earned the customer points.
    private Sale earnedSale(long actor) throws Exception {
        String currency = fetch("/me", OWNER).get("currency").asText();
        if (!ruleConfigured) {
            rewards.configure(actor, new Rewards.Setting(UUID.randomUUID(), "One point a dollar", "ORDER_COMPLETED", currency, 1,
                    BigDecimal.ZERO, BigDecimal.ZERO, null, false, true, 1,
                    Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.MILLIS), null, null, null));
            ruleConfigured = true;
        }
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
        assertThat(earned).as("points earned on the purchase").isPositive();
        long line = jdbc.queryForObject("select id from order_line where order_id=?", Long.class, id);
        return new Sale(shopper, buyer, id, receipt, line, total, earned);
    }

    private void refund(Sale sale, String key, BigDecimal amount) throws Exception {
        mvc.perform(as(post(BASE + "/me/payments/" + sale.receipt + "/refunds"), OWNER,
                "{\"key\":\"" + key + "\",\"lineId\":" + sale.line + ",\"amount\":" + amount.toPlainString() + ",\"reason\":\"Returned\"}"))
                .andExpect(status().isOk());
    }

    private java.util.List<java.util.Map<String, Object>> shortfalls(Sale sale) {
        return jdbc.queryForList("select details,company_id from platform_audit where action=? and details like ?",
                "Points shortfall on refund", "order #" + sale.id + " %");
    }

    @Test
    void aRefundIsRecordedAfterTheEarnedPointsWereSpentAndTheShortfallIsFlagged() throws Exception {
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        var sale = earnedSale(actor);

        // The customer spends everything they earned before the goods come back.
        rewards.adjust(actor, new Rewards.Adjustment(UUID.randomUUID(), sale.shopper, -sale.earned, "Spent elsewhere"));
        assertThat(rewards.wallet(sale.buyer).balance()).isZero();

        refund(sale, "short", sale.total);

        assertThat(rewards.wallet(sale.buyer).balance()).as("the balance never goes below zero").isZero();
        assertThat(jdbc.queryForObject("select count(*) from reward_transaction where order_id=? and payment_id is not null",
                Long.class, sale.id)).as("the refund is on record").isOne();
        var audit = shortfalls(sale);
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).get("details").toString()).contains(sale.earned + " points");
        assertThat(((Number) audit.get(0).get("company_id")).longValue()).isEqualTo(companyId(OWNER));

        // Repeating the refund with the same key records nothing more.
        refund(sale, "short", sale.total);
        assertThat(shortfalls(sale)).hasSize(1);
    }

    @Test
    void aShortfallIsNotCountedAgainOrTakenOutOfPointsEarnedLater() throws Exception {
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        var sale = earnedSale(actor);
        rewards.adjust(actor, new Rewards.Adjustment(UUID.randomUUID(), sale.shopper, -sale.earned, "Spent elsewhere"));

        BigDecimal first = sale.total.divide(BigDecimal.valueOf(2), 2, RoundingMode.DOWN);
        long firstTarget = first.multiply(BigDecimal.valueOf(sale.earned)).divide(sale.total, 0, RoundingMode.DOWN).longValueExact();
        assertThat(firstTarget).as("the first return is worth points").isPositive();
        refund(sale, "half-one", first);
        assertThat(rewards.wallet(sale.buyer).balance()).isZero();
        assertThat(shortfalls(sale)).hasSize(1);

        // Points the customer earns afterwards belong to them. The second return owes only the rest of this order's points.
        rewards.adjust(actor, new Rewards.Adjustment(UUID.randomUUID(), sale.shopper, 500, "Later purchase"));
        refund(sale, "half-two", sale.total.subtract(first));

        assertThat(rewards.wallet(sale.buyer).balance())
                .as("only the points still owed for this order are taken back")
                .isEqualTo(500 - (sale.earned - firstTarget));
        assertThat(shortfalls(sale)).as("no second shortfall: the later points covered the rest").hasSize(1);
    }
}

