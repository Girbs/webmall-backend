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

    protected long defaultLocationId(String user) throws Exception {
        for (JsonNode location : fetch("/me/locations", user)) {
            if (location.get("defaultLocation").asBoolean()) {
                return location.get("id").asLong();
            }
        }
        throw new IllegalStateException("No default location for " + user);
    }

    protected long locationIdByCode(String user, String code) throws Exception {
        for (JsonNode location : fetch("/me/locations", user)) {
            if (code.equals(location.get("code").asText())) {
                return location.get("id").asLong();
            }
        }
        throw new IllegalStateException("No location " + code);
    }
}
