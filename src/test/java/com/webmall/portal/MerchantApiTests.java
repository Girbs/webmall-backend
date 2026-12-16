package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Session, onboarding, business profile and tenant isolation. */
class MerchantApiTests extends PortalApiTestSupport {

    private static final String REGISTRATION = """
            {"legalName":"%s","displayName":"%s","merchantType":"INDIVIDUAL","businessCategory":"RETAIL",
             "email":"%s@shop.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":%s,"sellsInStore":false,"offersServices":false,
             "ownerFullName":"Owner","ownerEmail":"%s"}""";

    @Test
    void sessionExposesRoleAndPermissions() throws Exception {
        JsonNode owner = fetch("/me/session", OWNER);
        assertThat(owner.get("role").asText()).isEqualTo("OWNER");
        assertThat(owner.get("mockAuthentication").asBoolean()).isTrue();
        assertThat(owner.get("permissions").toString()).contains("USER_MANAGE");

        JsonNode staff = fetch("/me/session", STAFF);
        assertThat(staff.get("role").asText()).isEqualTo("STAFF");
        assertThat(staff.get("permissions").toString()).doesNotContain("USER_MANAGE", "LOCATION_CREATE");
        assertThat(staff.get("locationIds")).hasSize(1);
    }

    @Test
    void unknownMockUserIsUnauthenticated() throws Exception {
        mvc.perform(get(BASE + "/me").header("X-Mock-User", "nobody@nowhere.test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrationCreatesDefaultBranchAndOwnerAtomically() throws Exception {
        String body = REGISTRATION.formatted("Zed Ltd", "Zed Shop", "zed", "true", "zed.owner@shop.test");
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        JsonNode locations = fetch("/me/locations", "zed.owner@shop.test");
        assertThat(locations).hasSize(1);
        assertThat(locations.get(0).get("type").asText()).isEqualTo("BRANCH");
        assertThat(locations.get(0).get("defaultLocation").asBoolean()).isTrue();
        assertThat(fetch("/me/session", "zed.owner@shop.test").get("role").asText()).isEqualTo("OWNER");
    }

    @Test
    void duplicateOwnerEmailRollsBackTheWholeRegistration() throws Exception {
        String body = REGISTRATION.formatted("Dup Ltd", "Dup", "dup", "true", OWNER);
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        // the merchant row written before the failing listener must have been rolled back with it
        assertThat(fetch("/me/users", OWNER)).hasSize(3);
    }

    @Test
    void registrationRequiresAtLeastOneSalesChannel() throws Exception {
        String body = REGISTRATION.formatted("X", "X", "x", "false", "x.owner@shop.test");
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.anyChannelSelected").exists());
    }

    @Test
    void merchantsCannotSeeEachOthersData() throws Exception {
        assertThat(fetch("/me", OWNER).get("id").asLong()).isNotEqualTo(fetch("/me", SOLO).get("id").asLong());
        assertThat(fetch("/me/locations", SOLO)).hasSize(1);
        assertThat(fetch("/me/locations", OWNER).size()).isGreaterThanOrEqualTo(4);

        long enterpriseLocation = defaultLocationId(OWNER);
        mvc.perform(get(BASE + "/me/locations/" + enterpriseLocation).header("X-Mock-User", SOLO))
                .andExpect(status().isNotFound());
    }

    @Test
    void staleVersionOnProfileUpdateIsRejected() throws Exception {
        JsonNode merchant = fetch("/me", OWNER);
        String body = """
                {"legalName":"Maple Trading Inc.","displayName":"Maple Trading","businessCategory":"RETAIL",
                 "email":"contact@maple.demo.webmall.test","currency":"CAD","timezone":"America/Toronto",
                 "pricesIncludeTax":false,"defaultTaxRate":14.975,"sellsOnline":true,"sellsInStore":true,
                 "offersServices":false,"storefrontSlug":"maple","storefrontPublished":true,"version":%d}""";
        mvc.perform(as(put(BASE + "/me"), OWNER, body.formatted(merchant.get("version").asLong() + 99)))
                .andExpect(status().isConflict());
        mvc.perform(as(put(BASE + "/me"), OWNER, body.formatted(merchant.get("version").asLong())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storefrontSlug").value("maple"));
    }
}
