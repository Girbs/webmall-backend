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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared helpers for merchant-portal API tests; they run against the 'dev' profile seed data. */
@SpringBootTest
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
}
