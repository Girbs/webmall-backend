package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A merchant creating, pausing or resuming a campaign leaves an audit row naming the company and the person (audit F-12). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:merchantaudit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class MerchantCampaignAuditTests extends OrderTestSupport {
    @MockBean RecoveryMail mail;

    private int audits(String action, long company) {
        return jdbc.queryForObject("select count(*) from platform_audit where action=? and company_id=?",
                Integer.class, action, company);
    }

    @Test
    void aMerchantCampaignChangeIsAudited() throws Exception {
        long company = companyId(OWNER);
        long actor = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        String currency = fetch("/me", OWNER).get("currency").asText();
        String payload = "{\"name\":\"Audit offer\",\"currency\":\"" + currency
                + "\",\"startsAt\":\"2020-01-01T00:00:00Z\",\"percentOff\":5,\"combinable\":true}";
        int created = audits("Promotion created", company);
        int paused = audits("Promotion deactivated", company);
        int resumed = audits("Promotion activated", company);

        mvc.perform(as(post(BASE + "/me/promotions"), OWNER, payload)).andExpect(status().isOk());
        assertThat(audits("Promotion created", company)).isEqualTo(created + 1);
        var row = jdbc.queryForMap("select actor_id,details from platform_audit where action='Promotion created' and company_id=? order by id desc limit 1", company);
        assertThat(((Number) row.get("actor_id")).longValue()).isEqualTo(actor);
        assertThat(row.get("details").toString()).contains("Audit offer").contains("5%").contains(currency);

        long id = jdbc.queryForObject("select max(id) from reward where company_id=? and owner_type='MERCHANT'", Long.class, company);
        try {
            mvc.perform(as(post(BASE + "/me/promotions/" + id + "/enabled"), OWNER, "false")).andExpect(status().isOk());
            assertThat(audits("Promotion deactivated", company)).isEqualTo(paused + 1);
            mvc.perform(as(post(BASE + "/me/promotions/" + id + "/enabled"), OWNER, "true")).andExpect(status().isOk());
            assertThat(audits("Promotion activated", company)).isEqualTo(resumed + 1);
        } finally {
            // The database can be shared with other test classes, so leave no live discount behind.
            jdbc.update("update reward set enabled=false where id=?", id);
        }
    }
}
