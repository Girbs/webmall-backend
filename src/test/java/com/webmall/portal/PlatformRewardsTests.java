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
    void couponRulesExplainRefusalsEnforcePerCustomerLimitAndCanBeEnded() throws Exception {
        String user = shopper();
        long buyer = verifiedCustomer(user);
        String id = java.util.UUID.randomUUID().toString();
        String code = "LIMIT" + System.nanoTime() % 100000;
        var setting = new Rewards.Setting(java.util.UUID.fromString(id), "Limited", "PROMOTION", "CAD", 0,
                java.math.BigDecimal.ONE, new java.math.BigDecimal("5"), code, false, true, 5,
                java.time.Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS), null, 1);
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

}
