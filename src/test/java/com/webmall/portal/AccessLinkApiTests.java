package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Partner provisioning answer, permanent access link, token resolution and company isolation (test data only). */
@TestPropertySource(properties = "webmall.merchant-portal.base-url=https://portal.test.example")
class AccessLinkApiTests extends PortalApiTestSupport {

    private static final String BASE_URL = "https://portal.test.example";
    private static final Pattern URL_FORMAT = Pattern.compile(
            "https://portal\\.test\\.example/access/([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})");
    private static final String REQUEST = """
            {"legalName":"%s","displayName":"%s","merchantType":"ENTERPRISE","businessCategory":"RETAIL",
             "email":"%s@partner.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":true,"sellsInStore":false,"offersServices":false,
             "ownerFullName":"Pat Partner","ownerEmail":"%s"}""";
    private static final String RESOLVE = "/webmall/api/v1/access/resolve";

    private JsonNode register(String key, String ownerEmail) throws Exception {
        String body = REQUEST.formatted(key + " Ltd", key, key, ownerEmail);
        MvcResult result = mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static String tokenOf(JsonNode registration) {
        Matcher matcher = URL_FORMAT.matcher(registration.get("accessUrl").asText());
        assertThat(matcher.matches()).as("access URL %s", registration.get("accessUrl")).isTrue();
        return matcher.group(1);
    }

    private JsonNode resolve(String token) throws Exception {
        String body = mvc.perform(post(RESOLVE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessToken\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode fetchWithToken(String path, String token) throws Exception {
        String body = mvc.perform(get(BASE + path).header("X-Access-Token", token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void registrationReturnsCompanyUserAndAccessUrlAndKeepsTheExistingFields() throws Exception {
        JsonNode created = register("Alpha", "alpha.owner@partner.test");

        assertThat(created.get("success").asBoolean()).isTrue();
        assertThat(created.get("created").asBoolean()).isTrue();
        assertThat(created.get("id").asLong()).isPositive();                // existing field, unchanged
        assertThat(created.get("displayName").asText()).isEqualTo("Alpha"); // existing field, unchanged
        assertThat(created.get("companyId").asLong()).isEqualTo(created.get("id").asLong());
        assertThat(created.get("userId").asLong()).isPositive();
        tokenOf(created);
    }

    @Test
    void accessUrlUsesThePublicBaseUrlNeverAPrivateRailwayAddress() throws Exception {
        String url = register("Bravo", "bravo.owner@partner.test").get("accessUrl").asText();
        assertThat(url).startsWith(BASE_URL + "/access/").doesNotContain("railway.internal");
    }

    @Test
    void everyPartnerGetsADifferentToken() throws Exception {
        String first = tokenOf(register("Charlie", "charlie.owner@partner.test"));
        String second = tokenOf(register("Delta", "delta.owner@partner.test"));
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void repeatedProvisioningReusesCompanyUserAndToken() throws Exception {
        JsonNode first = register("Echo", "echo.owner@partner.test");
        JsonNode again = register("Echo", "echo.owner@partner.test");

        assertThat(again.get("created").asBoolean()).isFalse();
        assertThat(again.get("companyId").asLong()).isEqualTo(first.get("companyId").asLong());
        assertThat(again.get("userId").asLong()).isEqualTo(first.get("userId").asLong());
        assertThat(again.get("accessUrl").asText()).isEqualTo(first.get("accessUrl").asText());
        assertThat(fetch("/me/users", "echo.owner@partner.test")).hasSize(1);
    }

    @Test
    void anotherCompanyWithAnAlreadyRegisteredOwnerEmailIsStillRejected() throws Exception {
        register("Foxtrot", "foxtrot.owner@partner.test");
        String other = REQUEST.formatted("Other Ltd", "Other", "other", "foxtrot.owner@partner.test");
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(other))
                .andExpect(status().isConflict());
    }
    @Test
    void tokenResolvesToTheUserCompanyAndRoleWithoutSecrets() throws Exception {
        JsonNode created = register("Golf", "golf.owner@partner.test");
        String token = tokenOf(created);

        JsonNode session = resolve(token);
        assertThat(session.get("userId").asLong()).isEqualTo(created.get("userId").asLong());
        assertThat(session.get("merchantId").asLong()).isEqualTo(created.get("companyId").asLong());
        assertThat(session.get("email").asText()).isEqualTo("golf.owner@partner.test");
        assertThat(session.get("role").asText()).isEqualTo("OWNER");
        assertThat(session.get("permissions").toString()).contains("USER_MANAGE");
        assertThat(session.toString()).doesNotContain(token);
    }

    @Test
    void theSameTokenCanBeUsedAgainAndAgain() throws Exception {
        String token = tokenOf(register("Hotel", "hotel.owner@partner.test"));
        JsonNode first = resolve(token);
        assertThat(resolve(token)).isEqualTo(first);
        assertThat(resolve(token.toUpperCase())).isEqualTo(first);
    }

    @Test
    void unknownOrMalformedTokensAreRejected() throws Exception {
        for (String token : new String[]{"550e8400-e29b-41d4-a716-446655440000", "not-a-token", "1", "x' or '1'='1"}) {
            mvc.perform(post(RESOLVE).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"accessToken\":\"" + token + "\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post(RESOLVE).contentType(MediaType.APPLICATION_JSON).content("{\"accessToken\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theTokenAuthenticatesPortalCallsAndIsolatesCompanies() throws Exception {
        JsonNode india = register("India", "india.owner@partner.test");
        JsonNode juliet = register("Juliet", "juliet.owner@partner.test");

        assertThat(fetchWithToken("/me", tokenOf(india)).get("displayName").asText()).isEqualTo("India");
        assertThat(fetchWithToken("/me", tokenOf(juliet)).get("displayName").asText()).isEqualTo("Juliet");
        assertThat(fetchWithToken("/me/locations", tokenOf(india))).hasSize(1);
        JsonNode team = fetchWithToken("/me/users", tokenOf(india));
        assertThat(team).hasSize(1);
        assertThat(team.get(0).get("email").asText()).isEqualTo("india.owner@partner.test");
        assertThat(team.toString()).doesNotContain("accessToken");
    }

    @Test
    void anInvalidTokenHeaderIsNeverReplacedByAnotherIdentity() throws Exception {
        // the dev profile would sign in the demo owner, but a presented bad token is refused outright
        mvc.perform(get(BASE + "/me").header("X-Access-Token", "550e8400-e29b-41d4-a716-446655440000")
                .header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
    }
}
