package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Receipts, adjustments, transfers, counts, low stock, location scoping and tenant isolation of stock. */
class StockApiTests extends PortalApiTestSupport {

    static final String STOCK = BASE + "/me/stock";
    static final AtomicInteger SEQUENCE = new AtomicInteger();

    long leafCategory() throws Exception {
        for (JsonNode c : fetch("/me/catalog/categories", OWNER)) {
            if ("fashion-men".equals(c.get("slug").asText())) {
                return c.get("id").asLong();
            }
        }
        throw new IllegalStateException("No category");
    }

    /** Creates an ACTIVE single-variant product for the user and returns the variant id. */
    long newVariant(String user, String skuPrefix) throws Exception {
        String sku = skuPrefix + "-" + SEQUENCE.incrementAndGet();
        String body = """
                {"name":"Stock %s","categoryId":%d,"status":"ACTIVE","variants":[{"sku":"%s","price":10}]}"""
                .formatted(sku, leafCategory(), sku);
        String out = mvc.perform(as(post(BASE + "/me/catalog/products"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(out).get("variants").get(0).get("id").asLong();
    }

    String receiveBody(long locationId, long variantId, long quantity) {
        return """
                {"locationId":%d,"reference":"PO-1","lines":[{"variantId":%d,"quantity":%d}]}"""
                .formatted(locationId, variantId, quantity);
    }

    void receive(String user, long locationId, long variantId, long quantity) throws Exception {
        mvc.perform(as(post(STOCK + "/receipts"), user, receiveBody(locationId, variantId, quantity)))
                .andExpect(status().isOk());
    }

    String transferBody(long from, long to, long variantId, long quantity) {
        return """
                {"fromLocationId":%d,"toLocationId":%d,"lines":[{"variantId":%d,"quantity":%d}]}"""
                .formatted(from, to, variantId, quantity);
    }

    String adjustBody(long locationId, long variantId, long change, String reason, String note) {
        return """
                {"locationId":%d,"variantId":%d,"quantityChange":%d,"reason":"%s","note":%s}"""
                .formatted(locationId, variantId, change, reason, note == null ? "null" : "\"" + note + "\"");
    }

    /** Units of the variant at the location as the user sees them (0 when there is no row). */
    long quantity(String user, long locationId, long variantId) throws Exception {
        for (JsonNode row : fetch("/me/stock?locationId=" + locationId + "&size=100", user).get("content")) {
            if (row.get("variantId").asLong() == variantId) {
                return row.get("quantity").asLong();
            }
        }
        return 0;
    }

    JsonNode movements(String user, long locationId, long variantId) throws Exception {
        return fetch("/me/stock/movements?locationId=" + locationId + "&variantId=" + variantId, user).get("content");
    }

    @Test
    void receiptCreatesStockAndAnAuditLine() throws Exception {
        long main = defaultLocationId(OWNER);
        long variant = newVariant(OWNER, "RCV");
        String twoLinesSameVariant = """
                {"locationId":%d,"reference":"PO-7","note":"Dock 2","lines":[
                 {"variantId":%d,"quantity":5},{"variantId":%d,"quantity":3}]}""".formatted(main, variant, variant);
        JsonNode result = json.readTree(mvc.perform(as(post(STOCK + "/receipts"), OWNER, twoLinesSameVariant))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(result.get("batchId").asText()).isNotBlank();
        assertThat(result.get("stock").get(0).get("quantity").asLong()).isEqualTo(8);
        assertThat(quantity(OWNER, main, variant)).isEqualTo(8);

        JsonNode history = movements(OWNER, main, variant);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("type").asText()).isEqualTo("RECEIPT");
        assertThat(history.get(0).get("quantityChange").asLong()).isEqualTo(8);
        assertThat(history.get(0).get("quantityAfter").asLong()).isEqualTo(8);
        assertThat(history.get(0).get("reference").asText()).isEqualTo("PO-7");
        assertThat(history.get(0).get("createdBy").asText()).isEqualTo(OWNER);
    }

    @Test
    void receiptValidationRejectsBadInput() throws Exception {
        long main = defaultLocationId(OWNER);
        long variant = newVariant(OWNER, "BAD");
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, receiveBody(main, variant, 0))).andExpect(status().isBadRequest());
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, receiveBody(main, variant, -4))).andExpect(status().isBadRequest());
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, """
                {"locationId":%d,"lines":[]}""".formatted(main))).andExpect(status().isBadRequest());
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, receiveBody(main, 987654321L, 1))).andExpect(status().isNotFound());
        assertThat(quantity(OWNER, main, variant)).isZero();
    }

    @Test
    void adjustmentsNeverTakeStockBelowZeroAndNeedAReason() throws Exception {
        long main = defaultLocationId(OWNER);
        long variant = newVariant(OWNER, "ADJ");
        receive(OWNER, main, variant, 10);

        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, adjustBody(main, variant, -11, "LOST", null)))
                .andExpect(status().isConflict());
        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, adjustBody(main, variant, 0, "LOST", null)))
                .andExpect(status().isConflict());
        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, adjustBody(main, variant, -1, "OTHER", null)))
                .andExpect(status().isConflict());
        assertThat(quantity(OWNER, main, variant)).isEqualTo(10);

        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, adjustBody(main, variant, -4, "DAMAGED", "Water leak")))
                .andExpect(status().isOk());
        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, adjustBody(main, variant, 1, "FOUND", null)))
                .andExpect(status().isOk());
        assertThat(quantity(OWNER, main, variant)).isEqualTo(7);

        JsonNode history = movements(OWNER, main, variant); // newest first
        assertThat(history).hasSize(3);
        assertThat(history.get(0).get("reason").asText()).isEqualTo("FOUND");
        assertThat(history.get(1).get("reason").asText()).isEqualTo("DAMAGED");
        assertThat(history.get(1).get("quantityAfter").asLong()).isEqualTo(6);
    }

    @Test
    void transferMovesStockBetweenLocationsAndIsAllOrNothing() throws Exception {
        long main = defaultLocationId(OWNER);
        long warehouse = locationIdByCode(OWNER, "WH01");
        long a = newVariant(OWNER, "TRA");
        long b = newVariant(OWNER, "TRB");
        receive(OWNER, warehouse, a, 10);
        receive(OWNER, warehouse, b, 2);

        mvc.perform(as(post(STOCK + "/transfers"), OWNER, transferBody(warehouse, main, a, 4)))
                .andExpect(status().isOk());
        assertThat(quantity(OWNER, warehouse, a)).isEqualTo(6);
        assertThat(quantity(OWNER, main, a)).isEqualTo(4);
        assertThat(movements(OWNER, warehouse, a).get(0).get("type").asText()).isEqualTo("TRANSFER_OUT");
        assertThat(movements(OWNER, main, a).get(0).get("type").asText()).isEqualTo("TRANSFER_IN");
        assertThat(movements(OWNER, main, a).get(0).get("batchId").asText())
                .isEqualTo(movements(OWNER, warehouse, a).get(0).get("batchId").asText());

        // the second line is short, so the first line must not move either
        String twoLines = """
                {"fromLocationId":%d,"toLocationId":%d,"lines":[
                 {"variantId":%d,"quantity":1},{"variantId":%d,"quantity":3}]}""".formatted(warehouse, main, a, b);
        mvc.perform(as(post(STOCK + "/transfers"), OWNER, twoLines)).andExpect(status().isConflict());
        assertThat(quantity(OWNER, warehouse, a)).isEqualTo(6);
        assertThat(quantity(OWNER, main, a)).isEqualTo(4);
        assertThat(quantity(OWNER, warehouse, b)).isEqualTo(2);
        assertThat(quantity(OWNER, main, b)).isZero();

        mvc.perform(as(post(STOCK + "/transfers"), OWNER, transferBody(main, main, a, 1))).andExpect(status().isConflict());
    }

    @Test
    void countReplacesTheRecordedQuantityAndLogsOnlyDifferences() throws Exception {
        long main = defaultLocationId(OWNER);
        long a = newVariant(OWNER, "CNA");
        long b = newVariant(OWNER, "CNB");
        receive(OWNER, main, a, 10);
        receive(OWNER, main, b, 5);

        String count = """
                {"locationId":%d,"note":"Year end","lines":[
                 {"variantId":%d,"countedQuantity":7},{"variantId":%d,"countedQuantity":5}]}""".formatted(main, a, b);
        mvc.perform(as(post(STOCK + "/counts"), OWNER, count)).andExpect(status().isOk());

        assertThat(quantity(OWNER, main, a)).isEqualTo(7);
        assertThat(quantity(OWNER, main, b)).isEqualTo(5);
        JsonNode changed = movements(OWNER, main, a);
        assertThat(changed.get(0).get("type").asText()).isEqualTo("COUNT");
        assertThat(changed.get(0).get("quantityChange").asLong()).isEqualTo(-3);
        assertThat(movements(OWNER, main, b)).hasSize(1); // matching count wrote nothing

        String twice = """
                {"locationId":%d,"lines":[{"variantId":%d,"countedQuantity":1},{"variantId":%d,"countedQuantity":2}]}"""
                .formatted(main, a, a);
        mvc.perform(as(post(STOCK + "/counts"), OWNER, twice)).andExpect(status().isConflict());
    }

    @Test
    void lowStockUsesTheReorderLevel() throws Exception {
        long main = defaultLocationId(OWNER);
        long variant = newVariant(OWNER, "LOW");
        receive(OWNER, main, variant, 3);
        mvc.perform(as(put(STOCK + "/locations/" + main + "/variants/" + variant + "/reorder-level"), OWNER,
                "{\"reorderLevel\":5}")).andExpect(status().isOk());

        boolean listed = false;
        for (JsonNode row : fetch("/me/stock/low?locationId=" + main, OWNER)) {
            if (row.get("variantId").asLong() == variant) {
                listed = true;
                assertThat(row.get("lowStock").asBoolean()).isTrue();
            }
        }
        assertThat(listed).isTrue();

        receive(OWNER, main, variant, 10);
        for (JsonNode row : fetch("/me/stock/low?locationId=" + main, OWNER)) {
            assertThat(row.get("variantId").asLong()).isNotEqualTo(variant);
        }
        mvc.perform(as(put(STOCK + "/locations/" + main + "/variants/" + variant + "/reorder-level"), OWNER,
                "{\"reorderLevel\":-1}")).andExpect(status().isBadRequest());
    }

    @Test
    void rolesAndLocationScopeAreEnforcedByTheBackend() throws Exception {
        long main = defaultLocationId(OWNER);
        long store = locationIdByCode(OWNER, "DT01");
        long warehouse = locationIdByCode(OWNER, "WH01");
        long variant = newVariant(OWNER, "ROLE");
        receive(OWNER, warehouse, variant, 20);

        // staff may receive and adjust in their own location only
        receive(STAFF, store, variant, 5);
        mvc.perform(as(post(STOCK + "/adjustments"), STAFF, adjustBody(store, variant, -1, "DAMAGED", null)))
                .andExpect(status().isOk());
        mvc.perform(as(post(STOCK + "/receipts"), STAFF, receiveBody(main, variant, 1))).andExpect(status().isForbidden());
        mvc.perform(as(post(STOCK + "/receipts"), STAFF, receiveBody(warehouse, variant, 1)))
                .andExpect(status().isForbidden());

        // staff cannot transfer, count or set reorder levels
        mvc.perform(as(post(STOCK + "/transfers"), STAFF, transferBody(store, main, variant, 1)))
                .andExpect(status().isForbidden());
        mvc.perform(as(post(STOCK + "/counts"), STAFF, """
                {"locationId":%d,"lines":[{"variantId":%d,"countedQuantity":1}]}""".formatted(store, variant)))
                .andExpect(status().isForbidden());
        mvc.perform(as(put(STOCK + "/locations/" + store + "/variants/" + variant + "/reorder-level"), STAFF,
                "{\"reorderLevel\":3}")).andExpect(status().isForbidden());

        // staff only see their own location, and asking for another one is refused
        for (JsonNode row : fetch("/me/stock?size=100", STAFF).get("content")) {
            assertThat(row.get("locationId").asLong()).isEqualTo(store);
        }
        mvc.perform(get(BASE + "/me/stock?locationId=" + warehouse).header("X-Mock-User", STAFF))
                .andExpect(status().isForbidden());

        // the manager works in main + store, not in the warehouse; both ends of a transfer must be in scope
        mvc.perform(as(post(STOCK + "/transfers"), MANAGER, transferBody(store, main, variant, 2)))
                .andExpect(status().isOk());
        mvc.perform(as(post(STOCK + "/transfers"), MANAGER, transferBody(warehouse, main, variant, 2)))
                .andExpect(status().isForbidden());
        assertThat(quantity(OWNER, warehouse, variant)).isEqualTo(20);
    }

    @Test
    void anotherMerchantCannotSeeOrTouchTheStock() throws Exception {
        long main = defaultLocationId(OWNER);
        long variant = newVariant(OWNER, "ISO");
        receive(OWNER, main, variant, 4);
        long theirs = defaultLocationId(SOLO);

        mvc.perform(as(post(STOCK + "/receipts"), SOLO, receiveBody(theirs, variant, 1))).andExpect(status().isNotFound());
        mvc.perform(as(post(STOCK + "/receipts"), SOLO, receiveBody(main, variant, 1))).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/me/stock?locationId=" + main).header("X-Mock-User", SOLO))
                .andExpect(status().isNotFound());
        assertThat(fetch("/me/stock?size=100", SOLO).get("content")).isEmpty();
        assertThat(fetch("/me/stock/movements?variantId=" + variant, SOLO).get("content")).isEmpty();
        assertThat(quantity(OWNER, main, variant)).isEqualTo(4);
    }

    @Test
    void inactiveLocationsAndArchivedProductsCannotReceiveStock() throws Exception {
        long variant = newVariant(OWNER, "ARC");
        String code = "STK" + SEQUENCE.incrementAndGet();
        String created = mvc.perform(as(post(BASE + "/me/locations"), OWNER,
                        "{\"code\":\"" + code + "\",\"name\":\"Temp\",\"type\":\"STORE\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long temp = json.readTree(created).get("id").asLong();
        receive(OWNER, temp, variant, 2);
        mvc.perform(as(patch(BASE + "/me/locations/" + temp + "/status"), OWNER, "{\"active\":false}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, receiveBody(temp, variant, 1))).andExpect(status().isConflict());

        long main = defaultLocationId(OWNER);
        JsonNode products = fetch("/me/catalog/products?search=Stock ARC", OWNER).get("content");
        long productId = products.get(0).get("id").asLong();
        mvc.perform(as(patch(BASE + "/me/catalog/products/" + productId + "/archive"), OWNER, "{\"archived\":true}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(STOCK + "/receipts"), OWNER, receiveBody(main, variant, 1))).andExpect(status().isConflict());
    }

    @Test
    void parallelTransfersCannotOversellOrLoseUnits() throws Exception {
        long main = defaultLocationId(OWNER);
        long warehouse = locationIdByCode(OWNER, "WH01");
        long variant = newVariant(OWNER, "RACE");
        receive(OWNER, warehouse, variant, 10);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> attempts = new ArrayList<>();
            for (int i = 0; i < 6; i++) { // six requests of 3 units against a stock of 10: exactly three can win
                attempts.add(() -> mvc.perform(as(post(STOCK + "/transfers"), OWNER,
                        transferBody(warehouse, main, variant, 3))).andReturn().getResponse().getStatus());
            }
            int ok = 0;
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(attempts)) {
                codes.add(result.get());
            }
            for (int code : codes) {
                if (code == 200) {
                    ok++;
                }
            }
            assertThat(codes).as("status codes of the six transfers").containsOnly(200, 409);
            assertThat(ok).as("successful transfers out of %s", codes).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
        assertThat(quantity(OWNER, warehouse, variant)).isEqualTo(1);
        assertThat(quantity(OWNER, main, variant)).isEqualTo(9);
    }

    @Test
    void variantPickerSearchesTheMerchantsCatalogOnly() throws Exception {
        long variant = newVariant(OWNER, "PICK");
        boolean present = false;
        for (JsonNode row : fetch("/me/stock/variants?search=pick-", OWNER).get("content")) {
            present |= row.get("variantId").asLong() == variant;
        }
        assertThat(present).isTrue();
        assertThat(fetch("/me/stock/variants?search=pick-", SOLO).get("content")).isEmpty();
    }
}
