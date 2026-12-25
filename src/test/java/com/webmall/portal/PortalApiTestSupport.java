package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared helpers for merchant-portal API tests; they run against the 'dev' profile seed data. */
@SpringBootTest(properties = "webmall.provisioning.secret=integration-fixture-for-tests-only")
@AutoConfigureMockMvc
abstract class PortalApiTestSupport {

    static final String BASE = "/webmall/api/v1/merchants";
    static final String OWNER = "owner@demo.webmall.test";
    static final String MANAGER = "manager@demo.webmall.test";
    static final String STAFF = "staff@demo.webmall.test";
    static final String SOLO = "solo@demo.webmall.test";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper json;

    @org.springframework.boot.test.mock.mockito.MockBean
    protected com.webmall.identity.service.PasswordScreening screening;

    protected MockHttpServletRequestBuilder provision(String body) {
        String key = java.util.UUID.nameUUIDFromBytes(body.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString().replace("-", "").substring(0, 15);
        return post(BASE).secure(true).header("Authorization", "Bearer integration-fixture-for-tests-only")
                .header("X-Salesforce-Account", "001" + key).header("X-Salesforce-Contact", "003" + key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected MockHttpServletRequestBuilder activation(String token, String password) throws Exception {
        return post("/webmall/api/v1/access/activate").secure(true).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(java.util.Map.of("activationToken", token, "password", password)));
    }

    protected void onboard(String body) throws Exception {
        var response = mvc.perform(provision(body)).andExpect(status().isCreated()).andReturn().getResponse();
        String token = json.readTree(response.getContentAsString()).get("activationToken").asText();
        mvc.perform(activation(token, "test only passphrase for onboarding")).andExpect(status().isNoContent());
    }

    protected JsonNode fetch(String path, String user) throws Exception {
        String body = mvc.perform(get(BASE + path).header("X-Mock-User", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    protected MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder builder, String user, String body) {
        return builder.header("X-Mock-User", user).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected long defaultBranchId(String user) throws Exception {
        for (JsonNode branch : fetch("/me/branches", user)) {
            if (branch.get("defaultBranch").asBoolean()) {
                return branch.get("id").asLong();
            }
        }
        throw new IllegalStateException("No default branch for " + user);
    }

    protected long branchIdByCode(String user, String code) throws Exception {
        for (JsonNode branch : fetch("/me/branches", user)) {
            if (code.equals(branch.get("code").asText())) {
                return branch.get("id").asLong();
            }
        }
        throw new IllegalStateException("No branch " + code);
    }

    /** Id of the company role with this name, as the given user sees it. */
    protected long roleId(String user, String name) throws Exception {
        for (JsonNode role : fetch("/me/roles", user)) {
            if (name.equals(role.get("name").asText())) {
                return role.get("id").asLong();
            }
        }
        throw new IllegalStateException("No role " + name);
    }

    /** Id of a global (standard) permission set, by its seeded name. */
    protected long standardPermissionSetId(String user, String name) throws Exception {
        for (JsonNode set : fetch("/me/permission-sets", user)) {
            if (!set.get("custom").asBoolean() && name.equals(set.get("name").asText())) {
                return set.get("id").asLong();
            }
        }
        throw new IllegalStateException("No standard permission set " + name);
    }

    private static final java.util.concurrent.atomic.AtomicInteger PRODUCT_SEQUENCE =
            new java.util.concurrent.atomic.AtomicInteger();

    /** A new active product of the user's company; the unit decides whether quantities may have decimals. */
    protected long newProduct(String user, String unit) throws Exception {
        String sku = "TST-" + PRODUCT_SEQUENCE.incrementAndGet();
        String body = "{\"sku\":\"" + sku + "\",\"name\":\"Item " + sku + "\",\"unit\":\"" + unit + "\",\"salePrice\":9}";
        return json.readTree(mvc.perform(as(post(BASE + "/me/products"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    protected static String receptionBody(long branchId, long productId, String quantity, String cost) {
        return "{\"branchId\":" + branchId + ",\"lines\":[{\"productId\":" + productId + ",\"quantity\":" + quantity
                + ",\"unitCost\":" + cost + "}]}";
    }

    protected JsonNode draft(String user, long branchId, long productId, String quantity, String cost) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/receptions"), user,
                        receptionBody(branchId, productId, quantity, cost)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    /** Receives {@code quantity} of the product into the branch and posts it: the stock is on hand afterwards. */
    protected void stockIn(String user, long branchId, long productId, String quantity, String cost) throws Exception {
        long id = draft(user, branchId, productId, quantity, cost).get("id").asLong();
        mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), user, "")).andExpect(status().isOk());
    }

    /** Calculated stock of one product in one branch, as the consolidated inventory reports it. */
    protected java.math.BigDecimal onHand(String user, long branchId, long productId) throws Exception {
        for (JsonNode row : fetch("/me/inventory/stock?branchId=" + branchId, user)) {
            if (row.get("productId").asLong() == productId) {
                return row.get("onHand").decimalValue();
            }
        }
        return java.math.BigDecimal.ZERO;
    }

    private static final java.util.concurrent.atomic.AtomicInteger BRANCH_SEQUENCE =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * A new empty branch of the user's company (the owner holds every permission in it). Tests that freeze a branch,
     * like stock counts, use their own so they can never block the shared demo branches.
     */
    protected long newBranch(String user) throws Exception {
        String code = "CB" + BRANCH_SEQUENCE.incrementAndGet();
        String body = "{\"code\":\"" + code + "\",\"name\":\"Branch " + code + "\",\"type\":\"RETAIL_STORE\"}";
        return json.readTree(mvc.perform(as(post(BASE + "/me/branches"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    protected JsonNode startCount(String user, long branchId) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/stock-counts"), user, "{\"branchId\":" + branchId + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    protected static String countedBody(long productId, String quantity) {
        return "{\"items\":[{\"productId\":" + productId + ",\"countedQuantity\":" + quantity + "}]}";
    }

    protected JsonNode recordCount(String user, long countId, String body) throws Exception {
        return json.readTree(mvc.perform(as(put(BASE + "/me/stock-counts/" + countId + "/items"), user, body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    protected JsonNode balanceCount(String user, long countId) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/balance"), user, ""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Value (quantity x lot cost) of one product in one branch, as the consolidated inventory reports it. */
    protected java.math.BigDecimal valueOf(String user, long branchId, long productId) throws Exception {
        for (JsonNode row : fetch("/me/inventory/stock?branchId=" + branchId, user)) {
            if (row.get("productId").asLong() == productId) {
                return row.get("value").decimalValue();
            }
        }
        return java.math.BigDecimal.ZERO;
    }


}
