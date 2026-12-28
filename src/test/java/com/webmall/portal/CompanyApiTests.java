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
class CompanyApiTests extends PortalApiTestSupport {
    @org.springframework.boot.test.mock.mockito.MockBean
    com.webmall.shared.media.MediaStorage storage;

    private static final String REGISTRATION = """
            {"legalName":"%s","displayName":"%s","merchantType":"INDIVIDUAL","businessCategory":"RETAIL",
             "email":"%s@shop.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":%s,"sellsInStore":false,"offersServices":false,
             "ownerFullName":"Owner","ownerEmail":"%s"}""";

    @Test
    void sessionExposesOwnershipRolesAndPermissions() throws Exception {
        JsonNode owner = fetch("/me/session", OWNER);
        assertThat(owner.get("owner").asBoolean()).isTrue();
        assertThat(owner.get("mockAuthentication").asBoolean()).isTrue();
        assertThat(owner.get("permissions").toString()).contains("USER_MANAGE", "ROLE_MANAGE", "PERMISSION_SET_MANAGE");

        JsonNode staff = fetch("/me/session", STAFF);
        assertThat(staff.get("owner").asBoolean()).isFalse();
        assertThat(staff.get("permissions").toString()).doesNotContain("USER_MANAGE", "BRANCH_CREATE");
        assertThat(staff.get("branchIds")).hasSize(1);
        long staffBranch = staff.get("branchIds").get(0).asLong();
        assertThat(staff.get("branchRoles").get(String.valueOf(staffBranch)).get("roleName").asText())
                .isEqualTo("Staff");
    }

    @Test
    void unknownMockUserIsUnauthenticated() throws Exception {
        mvc.perform(get(BASE + "/me").header("X-Mock-User", "nobody@nowhere.test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrationCreatesDefaultBranchAndOwnerAtomically() throws Exception {
        String body = REGISTRATION.formatted("Zed Ltd", "Zed Shop", "zed", "true", "zed.owner@shop.test");
        onboard(body);

        JsonNode branches = fetch("/me/branches", "zed.owner@shop.test");
        assertThat(branches).hasSize(1);
        assertThat(branches.get(0).get("type").asText()).isEqualTo("HEADQUARTERS");
        assertThat(branches.get(0).get("defaultBranch").asBoolean()).isTrue();
        assertThat(fetch("/me/session", "zed.owner@shop.test").get("owner").asBoolean()).isTrue();
    }

    @Test
    void duplicateOwnerEmailRollsBackTheWholeRegistration() throws Exception {
        String body = REGISTRATION.formatted("Dup Ltd", "Dup", "dup", "true", OWNER);
        mvc.perform(provision(body))
                .andExpect(status().isConflict());
        // the company row written before the failing listener must have been rolled back with it
        assertThat(fetch("/me/users", OWNER)).hasSize(3);
    }

    @Test
    void registrationAllowsPresenceWithoutSalesChannels() throws Exception {
        String body = REGISTRATION.formatted("X", "X", "x", "false", "x.owner@shop.test");
        mvc.perform(provision(body))
                .andExpect(status().isCreated());
    }

    @Test
    void corporateLicenseChangesAreEnforcedOnNextRequest() throws Exception {
        String email="licensed.owner@shop.test";
        String body=REGISTRATION.formatted("Solo","Solo Artist","licensed","false",email);
        onboard(body);
        String key=java.util.UUID.nameUUIDFromBytes(body.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString().replace("-", "").substring(0,15);
        assertThat(fetch("/me/session",email).get("features").toString()).contains("PRESENCE").doesNotContain("SERVICES");
        String change="""
            {"code":"SERVICES","status":"%s","startAt":"2020-01-01T00:00:00Z","endAt":"%s"}
            """;
        for (String state : java.util.List.of("ACTIVE","SUSPENDED","EXPIRED")) {
            mvc.perform(post(BASE+"/licenses").secure(true).header("Authorization","Bearer integration-fixture-for-tests-only")
                    .header("X-Salesforce-Account","001"+key).header("X-Salesforce-Contact","003"+key)
                    .contentType("application/json").content(change.formatted(state.equals("EXPIRED")?"ACTIVE":state,
                            state.equals("EXPIRED")?"2021-01-01T00:00:00Z":"2099-01-01T00:00:00Z")))
                    .andExpect(status().isOk());
            assertThat(fetch("/me/session",email).get("permissions").toString().contains("ORDER_MANAGE")).isEqualTo(state.equals("ACTIVE"));
        }
        mvc.perform(post(BASE+"/governance").secure(true).header("Authorization","Bearer integration-fixture-for-tests-only")
                .header("X-Salesforce-Account","001"+key).header("X-Salesforce-Contact","003"+key)
                .contentType("application/json").content("""
                {"verified":true,"categories":["MUSIC","EDUCATION"]}
                """)).andExpect(status().isOk());
        assertThat(fetch("/me",email).get("secondaryCategories")).hasSize(2);
        mvc.perform(post(BASE+"/licenses").secure(true)).andExpect(status().isUnauthorized());
    }

    @Test
    void companiesCannotSeeEachOthersData() throws Exception {
        assertThat(fetch("/me", OWNER).get("id").asLong()).isNotEqualTo(fetch("/me", SOLO).get("id").asLong());
        assertThat(fetch("/me/branches", SOLO)).hasSize(1);
        assertThat(fetch("/me/branches", OWNER).size()).isGreaterThanOrEqualTo(4);

        long enterpriseBranch = defaultBranchId(OWNER);
        mvc.perform(get(BASE + "/me/branches/" + enterpriseBranch).header("X-Mock-User", SOLO))
                .andExpect(status().isNotFound());
    }

    @Test
    void setupTracksOnlyThisCompanyAndPostedPurchases() throws Exception {
        String email = "setup@shop.test";
        onboard(REGISTRATION.formatted("Setup Ltd", "Setup", "setup", "true", email));
        var initial = fetch("/me/setup", email);
        assertThat(initial.get("profile").asBoolean()).isFalse();
        assertThat(initial.get("catalog").asBoolean()).isFalse();
        assertThat(initial.get("reception").asBoolean()).isFalse();
        long product = newProduct(email, "UNIT");
        long branch = defaultBranchId(email);
        draft(email, branch, product, "5", "2");
        var pending = fetch("/me/setup", email);
        assertThat(pending.get("catalog").asBoolean()).isTrue();
        assertThat(pending.get("reception").asBoolean()).isFalse();
        stockIn(email, branch, product, "5", "2");
        assertThat(fetch("/me/setup", email).get("reception").asBoolean()).isTrue();
        mvc.perform(get(BASE + "/me/setup").header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
    }

    @Test
    void staleVersionOnProfileUpdateIsRejected() throws Exception {
        org.mockito.Mockito.when(storage.enabled()).thenReturn(true);
        org.mockito.Mockito.when(storage.url(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> "https://cdn.example/" + call.getArgument(0));
        JsonNode company = fetch("/me", OWNER);
        String body = """
                {"legalName":"Maple Trading Inc.","displayName":"Maple Trading","businessCategory":"RETAIL",
                 "email":"contact@maple.demo.webmall.test","currency":"CAD","timezone":"America/Toronto",
                 "pricesIncludeTax":false,"defaultTaxRate":14.975,"sellsOnline":true,"sellsInStore":true,
                 "offersServices":false,"tagline":"Maple","slogan":"  Fresh every day  ","storefrontSlug":"maple","storefrontPublished":true,"version":%d}""";
        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(64,32,1),"jpeg",bytes);
        body = body.replace("{", "{\"bannerImage\":\"" + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()) + "\",");
        bytes.reset();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32,32,2),"png",bytes);
        body = body.replace("{", "{\"logoImage\":\"" + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()) + "\",");
        mvc.perform(as(put(BASE + "/me"), OWNER, body.formatted(company.get("version").asLong() + 99)))
                .andExpect(status().isConflict());
        mvc.perform(as(put(BASE + "/me"), OWNER, body.formatted(company.get("version").asLong())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storefrontSlug").value("maple"))
                .andExpect(jsonPath("$.tagline").value("Maple"))
                .andExpect(jsonPath("$.slogan").value("Fresh every day"));
        mvc.perform(get(BASE + "/me").header("X-Mock-User", OWNER))
                .andExpect(jsonPath("$.slogan").value("Fresh every day"));
        var saved = fetch("/me",OWNER);
        assertThat(fetch("/me/setup", OWNER).path("logo").asBoolean()).isTrue();
        assertThat(fetch("/me/setup", OWNER).path("banner").asBoolean()).isTrue();
        assertThat(fetch("/me/banner", OWNER).path("logo").asText()).contains("/branding/logo/");
        String key = saved.get("bannerKey").asText();
        String url = "/webmall/api/v1/marketplace/sellers/maple/banner/" + key;
        mvc.perform(get(url)).andExpect(status().isFound());
        mvc.perform(get(url.substring(0, url.length()-1) + "x")).andExpect(status().isNotFound());
        assertThat(fetch("/me/banner", OWNER).get("image").asText()).isNotBlank();
        assertThat(fetch("/me/banner", SOLO).get("image").asText()).isEmpty();
        var clear = (com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body.formatted(saved.get("version").asLong()));
        clear.put("bannerImage","invalid");
        mvc.perform(as(put(BASE + "/me"),OWNER,clear.toString())).andExpect(status().isConflict());
        mvc.perform(get(url)).andExpect(status().isFound());
        clear.put("bannerImage","");
        clear.put("logoImage","");
        mvc.perform(as(put(BASE + "/me"),OWNER,clear.toString())).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        assertThat(fetch("/me/setup", OWNER).get("profile").asBoolean()).isTrue();
    }
}
