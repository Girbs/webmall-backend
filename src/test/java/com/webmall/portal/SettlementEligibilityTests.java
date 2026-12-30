package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import com.webmall.rewards.RewardService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Only completed, fully paid orders past the return window count as ready to settle (audit F-04). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "webmall.rewards.settlement-window=14d",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:settleeligible;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class SettlementEligibilityTests extends OrderTestSupport {
    @MockBean RecoveryMail mail;
    @Autowired RewardService campaigns;

    // A merchant with no orders yet has no row for the currency, which is the same as all zeros.
    private RewardService.Settlement figures(String currency) throws Exception {
        BigDecimal zero = BigDecimal.ZERO;
        return campaigns.report(companyId(OWNER)).settlements().stream().filter(s -> s.currency().equals(currency))
                .findFirst().orElse(new RewardService.Settlement(currency, zero, zero, zero, zero, zero, zero, zero, zero, zero,
                        zero, zero));
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @Test
    void anOrderIsReadyToSettleOnlyWhenCompletedPaidAndPastTheReturnWindow() throws Exception {
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        String currency = fetch("/me", OWNER).get("currency").asText();
        campaigns.create(null, actor, new RewardService.Create("Webmall ten", null, null, null, currency,
                BigDecimal.TEN, Instant.EPOCH, null, true, 1, "PHYSICAL", null));
        long campaign = jdbc.queryForObject("select max(id) from reward where owner_type='WEBMALL'", Long.class);
        try {
            var before = figures(currency);
            long product = pricedProduct(OWNER, "UNIT", "100");
            stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
            String shopper = shopper();
            var order = order(shopper, orderBody(companyId(OWNER), addressOf(shopper), null, product, "1"), 201);
            long id = order.get("id").asLong();
            BigDecimal total = order.get("total").decimalValue();

            var placed = figures(currency);
            BigDecimal owed = placed.committedFunding().subtract(before.committedFunding());
            assertThat(owed).as("the order carries Webmall funding").isPositive();
            assertThat(zeroIfNull(placed.pendingFunding()).subtract(zeroIfNull(before.pendingFunding())))
                    .as("an unpaid, open order is pending").isEqualByComparingTo(owed);
            assertThat(zeroIfNull(placed.eligibleFunding()).subtract(zeroIfNull(before.eligibleFunding())))
                    .isEqualByComparingTo("0");

            // Completed long ago but not paid: still pending.
            jdbc.update("update sales_order set stage='COMPLETED' where id=?", id);
            jdbc.update("insert into order_activity(order_id,event_type,occurred_at) values(?,?,?)", id, "COMPLETED",
                    java.sql.Timestamp.from(Instant.now().minus(15, ChronoUnit.DAYS)));
            assertThat(zeroIfNull(figures(currency).eligibleFunding()).subtract(zeroIfNull(before.eligibleFunding())))
                    .as("unpaid").isEqualByComparingTo("0");

            // Paid in full, but only just completed: inside the return window.
            mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), OWNER,
                    "{\"method\":\"CASH\",\"amount\":" + total.toPlainString() + "}")).andExpect(status().isCreated());
            jdbc.update("update order_activity set occurred_at=? where order_id=? and event_type='COMPLETED'",
                    java.sql.Timestamp.from(Instant.now().minus(2, ChronoUnit.DAYS)), id);
            assertThat(zeroIfNull(figures(currency).eligibleFunding()).subtract(zeroIfNull(before.eligibleFunding())))
                    .as("inside the return window").isEqualByComparingTo("0");

            // Past the window: ready.
            jdbc.update("update order_activity set occurred_at=? where order_id=? and event_type='COMPLETED'",
                    java.sql.Timestamp.from(Instant.now().minus(15, ChronoUnit.DAYS)), id);
            var ready = figures(currency);
            assertThat(zeroIfNull(ready.eligibleFunding()).subtract(zeroIfNull(before.eligibleFunding())))
                    .as("completed, paid and past the window").isEqualByComparingTo(owed);
            assertThat(zeroIfNull(ready.pendingFunding()).subtract(zeroIfNull(before.pendingFunding())))
                    .isEqualByComparingTo("0");
            assertThat(ready.committedFunding()).as("the existing total is unchanged").isEqualByComparingTo(placed.committedFunding());
        } finally {
            jdbc.update("update reward set enabled=false where id=?", campaign);
        }
    }
}
