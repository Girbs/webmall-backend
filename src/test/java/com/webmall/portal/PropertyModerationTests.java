package com.webmall.portal;

import com.webmall.identity.domain.User;
import com.webmall.identity.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Platform oversight: only the authenticated owner moderates, and a suspension holds against the listing's company. */
@TestPropertySource(properties = {"WEBMALL_PLATFORM_OWNER_ID=1", "WEBMALL_PLATFORM_OWNER_EMAIL=owner@demo.webmall.test",
        "spring.datasource.url=jdbc:h2:mem:realestate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
class PropertyModerationTests extends PropertyTestSupport {
    @org.springframework.boot.test.mock.mockito.MockBean com.webmall.identity.service.RecoveryMail mail;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    static final String ROOT = "/webmall/api/v1/platform/real-estate";
    static final String LOGIN = "{\"email\":\"owner@demo.webmall.test\",\"password\":\"test moderation passphrase\"}";

    private MockHttpSession platformOwner() throws Exception {
        User owner = users.findByEmailIgnoreCase(OWNER).orElseThrow();
        owner.setPasswordHash(encoder.encode("test moderation passphrase"));
        users.saveAndFlush(owner);
        return (MockHttpSession) mvc.perform(post("/webmall/api/v1/platform/login").secure(true)
                .contentType("application/json").content(LOGIN)).andExpect(status().isNoContent())
                .andReturn().getRequest().getSession(false);
    }

    @Test
    void reportedListingCanBeSuspendedAndStaysHiddenUntilRestored() throws Exception {
        long id = publishedHouse(OWNER);
        String reporter = shopper();
        mvc.perform(post(CustomerApiTests.CUSTOMERS + "/me/properties/" + id + "/report").header("X-Mock-User", reporter)
                .contentType("application/json").content("{\"reason\":\"Fake listing\"}")).andExpect(status().isNoContent());
        mvc.perform(get(ROOT + "/reports").secure(true).header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/listings/" + id + "/suspend").secure(true).contentType("application/json")
                .header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());

        var session = platformOwner();
        assertThat(mvc.perform(get(ROOT + "/reports").secure(true).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("Fake listing");
        mvc.perform(post(ROOT + "/listings/" + id + "/suspend").secure(true).session(session).contentType("application/json"))
                .andExpect(status().isOk());
        mvc.perform(get(PropertyMarketplaceTests.MARKET + "/" + id)).andExpect(status().isNotFound());
        mvc.perform(as(post(PROPERTIES + "/" + id + "/publish"), OWNER, "")).andExpect(status().isConflict());
        mvc.perform(as(post(PROPERTIES + "/" + id + "/unpublish"), OWNER, "")).andExpect(status().isConflict());

        mvc.perform(post(ROOT + "/listings/" + id + "/restore").secure(true).session(session).contentType("application/json"))
                .andExpect(status().isOk());
        act(OWNER, id + "/publish");
        mvc.perform(get(PropertyMarketplaceTests.MARKET + "/" + id)).andExpect(status().isOk());
        var overview = json.readTree(mvc.perform(get(ROOT + "/overview").secure(true).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(overview.get("published").asLong()).isGreaterThanOrEqualTo(1);
        // Decisions join the platform's company history.
        assertThat(jdbc.queryForList("select details from platform_audit where action='Real estate' and company_id=?",
                String.class, companyId(OWNER))).anyMatch(text -> text.equals("Suspended property #" + id))
                .anyMatch(text -> text.equals("Restored property #" + id));
    }
}
