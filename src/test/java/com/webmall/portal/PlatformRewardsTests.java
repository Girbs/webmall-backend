package com.webmall.portal;

import com.webmall.identity.repository.UserRepository;
import com.webmall.rewards.Rewards;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {"WEBMALL_PLATFORM_OWNER_ID=1","WEBMALL_PLATFORM_OWNER_EMAIL=owner@demo.webmall.test",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:platformrewards;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"})
class PlatformRewardsTests extends OrderTestSupport {
    @org.springframework.boot.test.mock.mockito.MockBean com.webmall.identity.service.RecoveryMail mail;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Rewards rewards;
    static final String ROOT = "/webmall/api/v1/platform/rewards";
    static final String PASSWORD = "test directory login passphrase";

    private MockHttpSession login() throws Exception {
        var owner = users.findByEmailIgnoreCase(OWNER).orElseThrow();
        owner.setPasswordHash(encoder.encode(PASSWORD));
        users.saveAndFlush(owner);
        return (MockHttpSession) mvc.perform(post("/webmall/api/v1/platform/login").secure(true)
                .contentType("application/json").content("{\"email\":\"" + OWNER + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }

    private long verifiedCustomer(String email) {
        jdbc.update("update customer set verified_at=current_timestamp where user_id=(select id from app_user where email=?)", email);
        return jdbc.queryForObject("select id from app_user where email=?", Long.class, email);
    }

    @Test
    void onlyTheSignedInPlatformOwnerMayReadOrChangeRewards() throws Exception {
        var session = login();
        for (String path : java.util.List.of("/overview", "/customers", "/ledger", "/vouchers", "/rules")) {
            mvc.perform(get(ROOT + path).secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(ROOT + path).secure(true).header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
            mvc.perform(get(ROOT + path).secure(true).session(session)).andExpect(status().isOk());
        }
        String revoke = "{\"reason\":\"Test\"}";
        mvc.perform(post(ROOT + "/vouchers/NONE/revoke").secure(true).contentType("application/json").content(revoke))
                .andExpect(status().isUnauthorized());
        // A signed-in owner is still refused from a cross-site request or without HTTPS.
        mvc.perform(post(ROOT + "/vouchers/NONE/revoke").secure(true).session(session).header("Sec-Fetch-Site", "cross-site")
                .contentType("application/json").content(revoke)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/vouchers/NONE/revoke").session(session)
                .contentType("application/json").content(revoke)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/vouchers/NONE/revoke").secure(true).session(session)
                .contentType("application/json").content(revoke)).andExpect(status().isNotFound());
    }

    @Autowired com.webmall.rewards.PlatformRewards platform;

    @Test
    void vouchersExpireAreRevokedAndBulkIssueIsIdempotentAndAudited() throws Exception {
        String user = shopper();
        long buyer = verifiedCustomer(user);
        long actor = 1L;
        var batch = new com.webmall.rewards.PlatformRewards.Bulk(java.util.UUID.randomUUID(),
                java.util.List.of(user, user.toUpperCase()), "GIFT", "CAD", java.math.BigDecimal.TEN, "Welcome back",
                java.time.Instant.now().plusSeconds(3600));
        long audits = jdbc.queryForObject("select count(*) from platform_audit where action='Voucher issued'", Long.class);
        assertThat(platform.issue(actor, batch)).isEqualTo(1);
        assertThat(platform.issue(actor, batch)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from platform_audit where action='Voucher issued'", Long.class))
                .isEqualTo(audits + 1);
        var credits = rewards.wallet(buyer).credits();
        assertThat(credits).hasSize(1);
        String code = credits.get(0).code();
        assertThat(credits.get(0).status()).isEqualTo("ACTIVE");
        assertThat(rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.TEN, "ONLINE").get(code))
                .isEqualByComparingTo("10");

        jdbc.update("update reward_coupon set expires_at=current_timestamp-interval '1' minute where code=?", code);
        assertThat(rewards.wallet(buyer).credits().get(0).status()).isEqualTo("EXPIRED");
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.TEN, "ONLINE"))
                .hasMessageContaining("expired");
        jdbc.update("update reward_coupon set expires_at=null where code=?", code);

        var reason = new com.webmall.rewards.PlatformRewards.Revoke(" Issued in error ");
        platform.revoke(actor, code, reason);
        platform.revoke(actor, code, reason);
        assertThatThrownBy(() -> platform.revoke(actor, code, new com.webmall.rewards.PlatformRewards.Revoke("Other")))
                .hasMessageContaining("already been revoked");
        assertThat(rewards.wallet(buyer).credits().get(0).status()).isEqualTo("REVOKED");
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.TEN, "ONLINE"))
                .hasMessageContaining("revoked");
        assertThat(jdbc.queryForObject("select count(*) from platform_audit where action='Voucher revoked'", Long.class))
                .isEqualTo(1);
        assertThat(platform.overview().voucherLiability()).noneMatch(m -> m.currency().equals("CAD")
                && m.amount().signum() < 0);
    }

    @Test
    void theOverviewValuesOutstandingPointsAtTheRateInForce() throws Exception {
        verifiedCustomer(shopper());
        String currency = "XQZ";
        // 10 points are worth 2.50 of this currency. An older rate is superseded by the one now in force.
        rewards.publish(new Rewards.Rule("rate-old-" + System.nanoTime(), "POINTS_CONVERSION", currency,
                java.time.Instant.now().minusSeconds(7200), null, 10, new java.math.BigDecimal("1"),
                java.math.BigDecimal.ZERO, null, false, true, 1, "Old rate", null, "operator", "ONLINE"));
        rewards.publish(new Rewards.Rule("rate-now-" + System.nanoTime(), "POINTS_CONVERSION", currency,
                java.time.Instant.now().minusSeconds(3600), null, 10, new java.math.BigDecimal("2.5"),
                java.math.BigDecimal.ZERO, null, false, true, 1, "Current rate", null, "operator", "ONLINE"));
        long user = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        jdbc.update("update app_user set reward_points_balance=reward_points_balance+40 where id=?", user);

        var overview = platform.overview();
        var estimate = overview.pointsValue().stream().filter(m -> m.currency().equals(currency)).findFirst();
        assertThat(estimate).isPresent();
        assertThat(estimate.get().amount())
                .isEqualByComparingTo(new java.math.BigDecimal(overview.pointsOutstanding()).multiply(new java.math.BigDecimal("0.25")));
    }

    // Audit F-12: a refusal used to say only "Check promotion eligibility, dates, limits and currency." for most causes.
    @Test
    void eachRefusalSaysWhatWasWrong() throws Exception {
        long buyer = verifiedCustomer(shopper());
        String currency = "XQY";
        rewards.publish(new Rewards.Rule("rate-msg-" + System.nanoTime(), "POINTS_CONVERSION", currency,
                java.time.Instant.now().minusSeconds(3600), null, 10, java.math.BigDecimal.ONE,
                new java.math.BigDecimal("50"), null, false, true, 1, "Message rate", null, "operator", "ONLINE"));
        var ten = new java.math.BigDecimal("10");
        var hundred = new java.math.BigDecimal("100");
        String generic = "Check promotion eligibility";

        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("TWICE", "TWICE"), currency, hundred, "ONLINE"))
                .hasMessageContaining("once").hasMessageNotContaining(generic);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("@POINTS-10", "@POINTS-20"), currency, hundred, "ONLINE"))
                .hasMessageContaining("one points redemption").hasMessageNotContaining(generic);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("@POINTS-15"), currency, hundred, "ONLINE"))
                .hasMessageContaining("multiple of 10").hasMessageNotContaining(generic);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("@POINTS-10"), currency, hundred, "ONLINE"))
                .hasMessageContaining("do not have that many points").hasMessageNotContaining(generic);
        jdbc.update("update app_user set reward_points_balance=100 where id=?", buyer);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("@POINTS-10"), currency, ten, "ONLINE"))
                .hasMessageContaining("Spend at least 50").hasMessageNotContaining(generic);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("@POINTS-10"), currency, hundred, "IN_STORE"))
                .hasMessageContaining("online").hasMessageNotContaining(generic);

        String first = "ALONE" + System.nanoTime() % 100000;
        String second = "OTHER" + System.nanoTime() % 100000;
        // reward_rule is unique on (kind, currency, effective_from), so the two rules need different start times.
        var start = java.time.Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        int offset = 0;
        for (String code : java.util.List.of(first, second))
            rewards.configure(1L, new Rewards.Setting(java.util.UUID.randomUUID(), code, "PROMOTION", currency, 0,
                    java.math.BigDecimal.ONE, java.math.BigDecimal.ZERO, code, false, false, 5,
                    start.plusSeconds(offset++), null, null, null));
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(first, second), currency, hundred, "ONLINE"))
                .hasMessageContaining("cannot be combined").hasMessageNotContaining(generic);
    }

    // Audit F-12: every refusal is recorded for support without the customer's email or the code itself.
    @Test
    void aRefusalIsLoggedWithItsReasonAndNoCustomerDetail() throws Exception {
        long buyer = verifiedCustomer(shopper());
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(Rewards.class);
        var captured = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        captured.start();
        logger.addAppender(captured);
        try {
            assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of("SECRETCODE1", "SECRETCODE1"), "CAD",
                    java.math.BigDecimal.TEN, "ONLINE")).isInstanceOf(com.webmall.shared.exception.BusinessRuleException.class);
        } finally {
            logger.detachAppender(captured);
        }
        assertThat(captured.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.INFO);
            assertThat(event.getFormattedMessage()).contains("once").doesNotContain("SECRETCODE1").doesNotContain("@");
        });
    }

    @Test
    void couponRulesExplainRefusalsEnforcePerCustomerLimitAndCanBeEnded() throws Exception {
        String user = shopper();
        long buyer = verifiedCustomer(user);
        String id = java.util.UUID.randomUUID().toString();
        String code = "LIMIT" + System.nanoTime() % 100000;
        var setting = new Rewards.Setting(java.util.UUID.fromString(id), "Limited", "PROMOTION", "CAD", 0,
                java.math.BigDecimal.ONE, new java.math.BigDecimal("5"), code, false, true, 5,
                java.time.Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS), null, 1, null);
        rewards.configure(1L, setting);
        rewards.configure(1L, setting);
        assertThat(jdbc.queryForObject("select count(*) from platform_audit where action='Reward rule' and details like ?",
                Long.class, "%Limited%")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select per_customer_limit from reward_rule where id=?", Integer.class, id)).isEqualTo(1);
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.ONE, "ONLINE"))
                .hasMessageContaining("Spend at least 5");
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(code), "USD", java.math.BigDecimal.TEN, "ONLINE"))
                .hasMessageContaining("different currency");
        assertThat(rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.TEN, "ONLINE").get(code))
                .isEqualByComparingTo("1");

        var rows = platform.rules();
        assertThat(rows).anyMatch(r -> r.id().equals(id) && r.status().equals("Active") && r.perCustomerLimit() == 1);
        platform.endRule(1L, id);
        assertThat(platform.rules()).anyMatch(r -> r.id().equals(id) && r.status().equals("Ended"));
        assertThatThrownBy(() -> platform.endRule(1L, id)).hasMessageContaining("running");
        assertThatThrownBy(() -> rewards.price(buyer, java.util.List.of(code), "CAD", java.math.BigDecimal.TEN, "ONLINE"))
                .hasMessageContaining("expired");
        assertThatThrownBy(() -> platform.endRule(1L, "missing")).hasMessageContaining("not found");
    }

    private Rewards.Setting percentageCode(String id, String code, java.math.BigDecimal cap) {
        return new Rewards.Setting(java.util.UUID.fromString(id), "Half off", "PROMOTION", "CAD", 0,
                new java.math.BigDecimal("50"), java.math.BigDecimal.ZERO, code, true, true, 5,
                java.time.Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS), null, null, cap);
    }

    // Audit F-05: a Webmall-funded percentage code made in the portal had no ceiling, so a mistyped value or a leaked
    // code could discount an order of any size.
    @Test
    void aPercentageCodeMadeInThePortalNeedsACapAndNeverDiscountsAboveIt() throws Exception {
        long buyer = verifiedCustomer(shopper());
        String uncapped = java.util.UUID.randomUUID().toString();
        String code = "CAP" + System.nanoTime() % 100000;
        assertThatThrownBy(() -> rewards.configure(1L, percentageCode(uncapped, code, null)))
                .hasMessageContaining("cap");
        assertThat(jdbc.queryForObject("select count(*) from reward_rule where id=?", Long.class, uncapped)).isZero();

        String capped = java.util.UUID.randomUUID().toString();
        String limited = "CAP" + System.nanoTime() % 100000 + "X";
        rewards.configure(1L, percentageCode(capped, limited, new java.math.BigDecimal("20")));
        assertThat(jdbc.queryForObject("select cap from reward_rule where id=?", java.math.BigDecimal.class, capped))
                .isEqualByComparingTo("20");
        // 50% of 100 is 50, held to the cap. Below the cap the percentage applies.
        assertThat(rewards.price(buyer, java.util.List.of(limited), "CAD", new java.math.BigDecimal("100"), "ONLINE").get(limited))
                .isEqualByComparingTo("20");
        assertThat(rewards.price(buyer, java.util.List.of(limited), "CAD", new java.math.BigDecimal("30"), "ONLINE").get(limited))
                .isEqualByComparingTo("15");

        // A cap means nothing on a fixed-value code, so it is refused rather than silently ignored.
        assertThatThrownBy(() -> rewards.configure(1L, new Rewards.Setting(java.util.UUID.randomUUID(), "Fixed", "PROMOTION",
                "CAD", 0, java.math.BigDecimal.ONE, java.math.BigDecimal.ZERO, "FIX" + System.nanoTime() % 100000, false, true, 5,
                java.time.Instant.now().minusSeconds(60), null, null, new java.math.BigDecimal("5"))))
                .hasMessageContaining("percentage");
    }

}
