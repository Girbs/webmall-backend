package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** The safety rules of receiving: no double counting, no over-receipt, locked paperwork, concurrency. */
class ReceptionRulesTests extends InventoryApiTestSupport {

    JsonNode pending(Item item, long quantity) throws Exception {
        return createReception(OWNER, receptionBody(defaultLocationId(OWNER), true,
                line(item, quantity, "5.00", "12.00"), ""));
    }

    @Test
    void theSameIdempotencyKeyCountsTheDeliveryOnlyOnce() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "IDM");
        JsonNode reception = pending(item, 10);
        long id = reception.get("id").asLong();
        String body = confirmBody("same-key", confirmLine(lineId(reception, item), 4, 0));

        confirm(OWNER, id, body);
        JsonNode again = confirm(OWNER, id, body); // double click, retry after a lost response ...
        assertThat(again.get("receivedUnits").asLong()).isEqualTo(4);
        assertThat(onHand(OWNER, main, item)).isEqualTo(4);
        assertThat(movements(OWNER, main, item)).hasSize(1);

        confirm(OWNER, id, confirmBody("another-key", confirmLine(lineId(reception, item), 2, 0)));
        assertThat(onHand(OWNER, main, item)).isEqualTo(6);
    }

    @Test
    void youCannotReceiveMoreThanIsStillExpected() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "OVR");
        JsonNode reception = pending(item, 10);
        long id = reception.get("id").asLong();
        long line = lineId(reception, item);

        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, confirmBody("o1", confirmLine(line, 11, 0))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, confirmBody("o2", confirmLine(line, 8, 3))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, confirmBody("o3", confirmLine(line, 0, 0))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, confirmBody("o4", confirmLine(line, -1, 0))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(onHand(OWNER, main, item)).isZero();

        confirm(OWNER, id, confirmBody("o5", confirmLine(line, 10, 0)));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, confirmBody("o6", confirmLine(line, 1, 0))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertThat(onHand(OWNER, main, item)).isEqualTo(10);
    }

    @Test
    void parallelConfirmationsCannotReceiveMoreThanExpected() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "PAR");
        JsonNode reception = pending(item, 10);
        long id = reception.get("id").asLong();
        long line = lineId(reception, item);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> attempts = new ArrayList<>();
            for (int i = 0; i < 6; i++) { // six different deliveries of 3 units against 10 expected: three can win
                String key = "p" + i;
                attempts.add(() -> mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER,
                        confirmBody(key, confirmLine(line, 3, 0)))).andReturn().getResponse().getStatus());
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(attempts)) {
                codes.add(result.get());
            }
            assertThat(codes).containsOnly(200, 409);
            assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
        assertThat(onHand(OWNER, main, item)).isEqualTo(9);
        assertThat(fetch("/me/receptions/" + id, OWNER).get("pendingUnits").asLong()).isEqualTo(1);
    }

    @Test
    void parallelRetriesOfTheSameKeyCountOnce() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "RET");
        JsonNode reception = pending(item, 10);
        long id = reception.get("id").asLong();
        String body = confirmBody("retry", confirmLine(lineId(reception, item), 5, 0));

        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Callable<Integer>> attempts = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                attempts.add(() -> mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER, body))
                        .andReturn().getResponse().getStatus());
            }
            for (Future<Integer> result : pool.invokeAll(attempts)) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(onHand(OWNER, main, item)).isEqualTo(5);
    }

    @Test
    void pricesAreLockedOnceGoodsArrivedAndTheRestCanBeClosedShort() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "LCK");
        JsonNode reception = pending(item, 10);
        long id = reception.get("id").asLong();
        long version = reception.get("version").asLong();
        String edited = receptionBody(main, true, line(item, 12, "5.00", "12.00"), "")
                .replace("\"submit\":true", "\"submit\":true,\"version\":" + version);

        mvc.perform(as(put(RECEPTIONS + "/" + id), OWNER, edited)).andExpect(statusIs(200)); // still editable
        confirm(OWNER, id, confirmBody("k1", confirmLine(lineId(fetch("/me/receptions/" + id, OWNER), item), 5, 0)));
        mvc.perform(as(put(RECEPTIONS + "/" + id), OWNER, edited.replace(",\"version\":" + version, "")))
                .andExpect(statusIs(409));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/cancel"), OWNER, "{\"reason\":\"changed my mind\"}"))
                .andExpect(statusIs(409));

        JsonNode closed = json.readTree(mvc.perform(as(post(RECEPTIONS + "/" + id + "/close"), OWNER,
                "{\"reason\":\"supplier is out of stock\"}")).andExpect(statusIs(200)).andReturn().getResponse()
                .getContentAsString());
        assertThat(closed.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(closed.get("closedShort").asBoolean()).isTrue();
        assertThat(closed.get("pendingUnits").asLong()).isZero();
        assertThat(closed.get("events").toString()).contains("not delivered");
        assertThat(overview(OWNER, main, item).get("pending").asLong()).isZero();
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/close"), OWNER, "{\"reason\":\"again\"}"))
                .andExpect(statusIs(409));
    }

    @Test
    void draftsExpectNothingUntilConfirmedAndCancelledReceptionsAreDead() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "DRF");
        JsonNode draft = createReception(OWNER, receptionBody(main, false, line(item, 5, "5.00", "12.00"), ""));
        long id = draft.get("id").asLong();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(overview(OWNER, main, item)).isNull();
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER,
                confirmBody("d", confirmLine(lineId(draft, item), 1, 0)))).andExpect(statusIs(409));

        JsonNode submitted = json.readTree(mvc.perform(as(post(RECEPTIONS + "/" + id + "/submit"), OWNER, "{}"))
                .andExpect(statusIs(200)).andReturn().getResponse().getContentAsString());
        assertThat(submitted.get("status").asText()).isEqualTo("PENDING");
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/submit"), OWNER, "{}")).andExpect(statusIs(409));

        mvc.perform(as(post(RECEPTIONS + "/" + id + "/cancel"), OWNER, "{\"reason\":\"duplicate order\"}"))
                .andExpect(statusIs(200));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), OWNER,
                confirmBody("e", confirmLine(lineId(draft, item), 1, 0)))).andExpect(statusIs(409));
        assertThat(fetch("/me/receptions/" + id, OWNER).get("cancelReason").asText()).isEqualTo("duplicate order");
        assertThat(onHand(OWNER, main, item)).isZero();
    }

    @Test
    void thePaperworkRefusesBadInput() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "BAD");
        String twice = receptionBody(main, true, line(item, 1, "5", "9") + "," + line(item, 2, "5", "9"), "");
        mvc.perform(as(post(RECEPTIONS), OWNER, twice)).andExpect(statusIs(409));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true, line(item, 0, "5", "9"), "")))
                .andExpect(statusIs(400));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true, line(item, 1, "-5", "9"), "")))
                .andExpect(statusIs(400));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true, line(item, 1, "5", "9"),
                expense("TRANSPORT", "-1", "VALUE")))).andExpect(statusIs(400));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true, "", ""))).andExpect(statusIs(400));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true, line(item, 1, "5", "9"), "")
                .replace("\"lines\"", "\"documents\":[{\"label\":\"x\",\"url\":\"http://insecure\"}],\"lines\""))).andExpect(statusIs(400));
        mvc.perform(as(post(RECEPTIONS), OWNER, receptionBody(main, true,
                line(new Item(987654321L, "NOPE"), 1, "5", "9"), ""))).andExpect(statusIs(404));
    }

    @Test
    void staffConfirmQuantitiesButNeverSeeOrSetCosts() throws Exception {
        long store = locationIdByCode(OWNER, "DT01"); // the staff member works here
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "ROL");
        JsonNode reception = createReception(OWNER, receptionBody(store, true, line(item, 10, "5.00", "12.00"),
                expense("TRANSPORT", "10.00", "VALUE")));
        long id = reception.get("id").asLong();

        // staff cannot create, edit, cancel or preview receptions
        String body = receptionBody(store, true, line(item, 1, "5", "9"), "");
        mvc.perform(as(post(RECEPTIONS), STAFF, body)).andExpect(statusIs(403));
        mvc.perform(as(put(RECEPTIONS + "/" + id), STAFF, body)).andExpect(statusIs(403));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/cancel"), STAFF, "{\"reason\":\"x\"}")).andExpect(statusIs(403));
        mvc.perform(as(post(RECEPTIONS + "/preview"), STAFF, body)).andExpect(statusIs(403));

        // ... but see the reception without a single price, cost, expense or financial figure
        JsonNode asStaff = fetch("/me/receptions/" + id, STAFF);
        assertThat(asStaff.get("costsVisible").asBoolean()).isFalse();
        assertThat(asStaff.get("financials").isNull()).isTrue();
        assertThat(asStaff.get("expenses")).isEmpty();
        assertThat(asStaff.get("lines").get(0).get("unitPrice").isNull()).isTrue();
        assertThat(asStaff.get("lines").get(0).get("listPrice").isNull()).isTrue();
        for (String money : new String[]{"purchaseTotal", "otherFees", "expectedSales", "taxAmount", "netTotal",
                "unitLandedCost", "taxRate"}) {
            assertThat(asStaff.get("lines").get(0).get(money).isNull()).as("staff must not see " + money).isTrue();
        }
        assertThat(asStaff.get("expenseTotals")).isEmpty();
        assertThat(asStaff.get("lines").get(0).get("categoryName").asText()).isEqualTo("Fashion"); // facts stay visible
        assertThat(asStaff.get("lines").get(0).get("available").isNumber()).isTrue();
        assertThat(asStaff.get("lines").get(0).get("expectedQuantity").asLong()).isEqualTo(10);
        assertThat(asStaff.toString()).doesNotContain("unitLandedCost\":6").doesNotContain("landedTotal");
        for (JsonNode row : fetch("/me/receptions", STAFF).get("content")) {
            assertThat(row.get("landedTotal").isNull()).isTrue();
        }

        // staff confirm what arrived at their own location
        JsonNode done = confirm(STAFF, id, confirmBody("s1", confirmLine(lineId(reception, item), 10, 0)));
        assertThat(done.get("status").asText()).isEqualTo("RECEIVED");
        JsonNode staffRow = overview(STAFF, store, item);
        assertThat(staffRow.get("onHand").asLong()).isEqualTo(10);
        assertThat(staffRow.get("avgUnitCost").isNull()).isTrue();
        assertThat(staffRow.get("stockValue").isNull()).isTrue();
        assertThat(movements(STAFF, store, item).get(0).get("unitCost").isNull()).isTrue();
        assertThat(movements(STAFF, store, item).get(0).get("valueChange").isNull()).isTrue();
        // the owner still sees the real cost: 5.00 + 1.00 of transport
        assertThat(overview(OWNER, store, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");

        // staff cannot receive into a location they are not assigned to
        JsonNode elsewhere = createReception(OWNER, receptionBody(main, true, line(item, 2, "5", "9"), ""));
        mvc.perform(as(post(RECEPTIONS + "/" + elsewhere.get("id").asLong() + "/confirm"), STAFF,
                confirmBody("s2", confirmLine(lineId(elsewhere, item), 1, 0)))).andExpect(statusIs(404));
        // a manager works in main and the store, so the manager may create here
        mvc.perform(as(post(RECEPTIONS), MANAGER, body)).andExpect(statusIs(201));
    }

    @Test
    void anotherMerchantCannotSeeOrTouchReceptions() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "ISO");
        JsonNode reception = pending(item, 5);
        long id = reception.get("id").asLong();
        long theirs = defaultLocationId(SOLO);

        mvc.perform(get(RECEPTIONS + "/" + id).header("X-Mock-User", SOLO)).andExpect(statusIs(404));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/confirm"), SOLO,
                confirmBody("t1", confirmLine(lineId(reception, item), 1, 0)))).andExpect(statusIs(404));
        mvc.perform(as(post(RECEPTIONS + "/" + id + "/cancel"), SOLO, "{\"reason\":\"x\"}")).andExpect(statusIs(404));
        mvc.perform(as(post(RECEPTIONS), SOLO, receptionBody(theirs, true, line(item, 1, "5", "9"), "")))
                .andExpect(statusIs(404)); // the item belongs to another merchant
        mvc.perform(as(post(RECEPTIONS), SOLO, receptionBody(main, true, line(item, 1, "5", "9"), "")))
                .andExpect(statusIs(404)); // so does the location
        assertThat(fetch("/me/receptions", SOLO).get("content")).isEmpty();
        assertThat(fetch("/me/stock/overview", SOLO).get("content")).isEmpty();
        assertThat(onHand(OWNER, main, item)).isZero();
    }

    @Test
    void quickReceiveStillWorksAndLeavesAReceptionBehind() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "QCK");
        JsonNode result = json.readTree(mvc.perform(as(post(STOCK + "/receipts"), OWNER, """
                {"locationId":%d,"reference":"DN-77","note":"Dock 2","lines":[{"variantId":%d,"quantity":7}]}"""
                .formatted(main, item.id()))).andExpect(statusIs(200)).andReturn().getResponse().getContentAsString());

        assertThat(result.get("stock").get(0).get("quantity").asLong()).isEqualTo(7);
        JsonNode move = movements(OWNER, main, item).get(0);
        assertThat(move.get("reference").asText()).isEqualTo("DN-77");
        assertThat(move.get("sourceType").asText()).isEqualTo("RECEPTION");
        JsonNode created = fetch("/me/receptions?search=DN-77", OWNER).get("content").get(0);
        assertThat(created.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(created.get("receivedUnits").asLong()).isEqualTo(7);
        // no price was given, so the units enter at the declared catalog cost, or 0 when there is none
        assertThat(overview(OWNER, main, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("0");
    }
}
