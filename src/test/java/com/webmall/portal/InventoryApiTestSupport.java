package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextHolder;
import com.webmall.shared.security.Role;
import com.webmall.stock.api.StockGateway;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Helpers for the receiving, valuation, transfer and reservation tests (they share the dev seed data). */
abstract class InventoryApiTestSupport extends PortalApiTestSupport {

    static final String STOCK = BASE + "/me/stock";
    static final String RECEPTIONS = BASE + "/me/receptions";
    static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired
    StockGateway gateway;

    /** Runs a stock-gateway call as the owner (these methods have no controller; orders will call them). */
    <T> T asOwner(Supplier<T> call) throws Exception {
        JsonNode session = fetch("/me/session", OWNER);
        MerchantContextHolder.set(new MerchantContext(session.get("userId").asLong(),
                session.get("merchantId").asLong(), OWNER, "Owner", Role.OWNER, Set.of()));
        try {
            return call.get();
        } finally {
            MerchantContextHolder.clear();
        }
    }

    /** A catalog variant created for a test: its id and its (unique) SKU. */
    record Item(long id, String sku) {
    }

    long leafCategory() throws Exception {
        for (JsonNode c : fetch("/me/catalog/categories", OWNER)) {
            if ("fashion-men".equals(c.get("slug").asText())) {
                return c.get("id").asLong();
            }
        }
        throw new IllegalStateException("No category");
    }

    Item newItem(String user, String prefix) throws Exception {
        String sku = prefix + "-" + SEQ.incrementAndGet();
        String body = """
                {"name":"Inv %s","categoryId":%d,"status":"ACTIVE","variants":[{"sku":"%s","price":10}]}"""
                .formatted(sku, leafCategory(), sku);
        String out = mvc.perform(as(post(BASE + "/me/catalog/products"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new Item(json.readTree(out).get("variants").get(0).get("id").asLong(), sku);
    }

    // ---- request bodies -----------------------------------------------------------------------------------------

    String line(Item item, long quantity, String unitPrice, String listPrice) {
        return """
                {"variantId":%d,"expectedQuantity":%d,"unitPrice":%s,"listPrice":%s,"taxRate":0}"""
                .formatted(item.id(), quantity, unitPrice, listPrice);
    }

    String expense(String category, String amount, String method) {
        return """
                {"category":"%s","amount":%s,"allocationMethod":"%s"}""".formatted(category, amount, method);
    }

    String receptionBody(long locationId, boolean submit, String lines, String expenses) {
        return """
                {"locationId":%d,"submit":%s,"purchaseOrderRef":"PO-T","lines":[%s],"expenses":[%s]}"""
                .formatted(locationId, submit, lines, expenses);
    }

    String confirmBody(String key, String... lines) {
        return """
                {"idempotencyKey":"%s","lines":[%s]}""".formatted(key, String.join(",", lines));
    }

    String confirmLine(long lineId, long received, long rejected) {
        return """
                {"lineId":%d,"receivedQuantity":%d,"rejectedQuantity":%d}""".formatted(lineId, received, rejected);
    }

    // ---- calls --------------------------------------------------------------------------------------------------

    JsonNode createReception(String user, String body) throws Exception {
        return json.readTree(mvc.perform(as(post(RECEPTIONS), user, body)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    JsonNode confirm(String user, long receptionId, String body) throws Exception {
        return json.readTree(mvc.perform(as(post(RECEPTIONS + "/" + receptionId + "/confirm"), user, body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    long lineId(JsonNode reception, Item item) {
        for (JsonNode line : reception.get("lines")) {
            if (line.get("variantId").asLong() == item.id()) {
                return line.get("id").asLong();
            }
        }
        throw new IllegalStateException("No line for " + item.sku());
    }

    /** The stock overview row of the item at the location (null when it has no stock row yet). */
    JsonNode overview(String user, long locationId, Item item) throws Exception {
        String path = "/me/stock/overview?locationId=" + locationId + "&search=" + item.sku() + "&size=10";
        for (JsonNode row : fetch(path, user).get("content")) {
            if (row.get("variantId").asLong() == item.id()) {
                return row;
            }
        }
        return null;
    }

    long onHand(String user, long locationId, Item item) throws Exception {
        JsonNode row = overview(user, locationId, item);
        return row == null ? 0 : row.get("onHand").asLong();
    }

    JsonNode movements(String user, long locationId, Item item) throws Exception {
        return fetch("/me/stock/movements?locationId=" + locationId + "&variantId=" + item.id(), user)
                .get("content");
    }

    int statusOf(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    int getStatus(String path, String user) throws Exception {
        return statusOf(get(BASE + path).header("X-Mock-User", user));
    }

    /** Matches an exact HTTP status code (the 4xx cases are asserted by number, as the portal sees them). */
    static org.springframework.test.web.servlet.ResultMatcher statusIs(int code) {
        return result -> org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus())
                .as("HTTP status of %s %s: %s", result.getRequest().getMethod(), result.getRequest().getRequestURI(),
                        result.getResponse().getContentAsString())
                .isEqualTo(code);
    }
}
