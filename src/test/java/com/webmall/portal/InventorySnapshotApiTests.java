package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InventorySnapshotApiTests extends OrderTestSupport {
    private static final String PATH = "/me/inventory/snapshots";

    private long capture(long branch) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + PATH), OWNER, "{\"branchId\":" + branch + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).asLong();
    }

    @Test
    void capturesPostedPhysicalLotsAndRetainsHistoricalReservations() throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "7");
        stockIn(OWNER, branch, product, "4", "2");
        stockIn(OWNER, branch, product, "6", "3");
        draft(OWNER, branch, product, "100", "4");
        String shopper = shopper();
        long order = order(shopper, orderBody(companyId(OWNER), addressOf(shopper), null, product, "10"), 201)
                .get("id").asLong();
        stockIn(OWNER, newBranch(OWNER), product, "11", "1");
        long id = capture(branch);
        var list = fetch(PATH + "?branchId=" + branch, OWNER);
        assertThat(list).hasSize(1);
        assertThat(list.at("/0/products").asInt()).isOne();
        assertThat(list.at("/0/cost").decimalValue()).isEqualByComparingTo("26");
        assertThat(list.at("/0/retail").decimalValue()).isEqualByComparingTo("70");
        var original = fetch(PATH + "/" + id, OWNER);
        assertThat(original.path("stockCount").isObject()).isFalse();
        assertThat(original.get("branchId").asLong()).isEqualTo(branch);
        assertThat(original.get("lines")).hasSize(2);
        for (var line : original.get("lines")) {
            assertThat(line.get("physical").decimalValue()).isEqualByComparingTo(line.get("reserved").decimalValue());
            assertThat(line.get("available").decimalValue()).isZero();
            assertThat(line.get("receptionLineId").asLong()).isPositive();
        }
        var count = startCount(OWNER, branch);
        assertThat(count.get("items")).hasSize(1);
        assertThat(count.at("/items/0/systemQuantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(count.at("/items/0/countedQuantity").isNull()).isTrue();
        var auto = fetch(PATH + "/" + count.get("snapshotId").asLong(), OWNER);
        assertThat(count.get("branchId").asLong()).isEqualTo(branch);
        assertThat(auto.get("branchId").asLong()).isEqualTo(branch);
        assertThat(fetch("/me/stock-counts/" + count.get("id").asLong(), OWNER).get("snapshotId"))
                .isEqualTo(auto.get("id"));
        assertThat(auto.at("/stockCount/id")).isEqualTo(count.get("id"));
        assertThat(auto.at("/stockCount/reference")).isEqualTo(count.get("reference"));
        assertThat(auto.get("takenAt")).isEqualTo(count.get("snapshotTakenAt"));
        assertThat(auto.get("lines")).hasSize(2);
        var recorded = recordCount(OWNER, count.get("id").asLong(), countedBody(product, "0"));
        assertThat(recorded.at("/items/0/difference").decimalValue()).isEqualByComparingTo("-10");
        mvc.perform(as(post(BASE + "/me/stock-counts/" + count.get("id").asLong() + "/cancel"), OWNER, ""))
                .andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/orders/" + order + "/shipments"), OWNER, "{}"))
                .andExpect(status().isCreated());
        assertThat(fetch(PATH + "/" + id, OWNER)).isEqualTo(original);
        assertThat(fetch(PATH + "/" + capture(branch), OWNER).get("lines")).isEmpty();
    }

    @Test
    void preservesPartialReservationsAfterCancellationAndNeverRepricesCapturedLots() throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "8");
        stockIn(OWNER, branch, product, "10", "1.25");
        String shopper = shopper();
        long order = order(shopper, orderBody(companyId(OWNER), addressOf(shopper), null, product, "3"), 201)
                .get("id").asLong();
        long id = capture(branch);
        shopperAction(shopper, order, "cancel", 200);
        var historical = fetch(PATH + "/" + id, OWNER).at("/lines/0");
        assertThat(historical.get("available").decimalValue()).isEqualByComparingTo("7");
        assertThat(historical.get("reservedValue").decimalValue()).isEqualByComparingTo("3.75");
        assertThat(historical.get("availableValue").decimalValue()).isEqualByComparingTo("8.75");
        assertThat(historical.get("retail").decimalValue()).isEqualByComparingTo("80");
        jdbc.update("update product set sale_price=11, updated_at=current_timestamp where id=?", product);
        var edited = fetch(PATH + "/" + id, OWNER).at("/lines/0");
        assertThat(edited.get("retail").isNull()).isTrue();
        assertThat(edited.get("cost")).isEqualTo(historical.get("cost"));
        assertThat(fetch(PATH + "?branchId=" + branch, OWNER).at("/0/retail").isNull()).isTrue();
    }

    @Test
    void failedCountRollsBackCaptureAndOtherTenantsAndBranchesCannotReadIt() throws Exception {
        long branch = newBranch(OWNER);
        stockIn(OWNER, branch, pricedProduct(OWNER, "UNIT", "5"), "2", "1");
        var count = startCount(OWNER, branch);
        long id = count.get("snapshotId").asLong();
        String body = "{\"branchId\":" + branch + "}";
        mvc.perform(as(post(BASE + "/me/stock-counts"), OWNER, body)).andExpect(status().isConflict());
        assertThat(fetch(PATH + "?branchId=" + branch, OWNER)).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from inventory_snapshot_line where branch_id=?", Integer.class, branch)).isOne();
        mvc.perform(as(post(BASE + PATH), STAFF, body)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + PATH + "/" + id).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + PATH + "/" + id).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        for (var snapshot : fetch(PATH, STAFF)) assertThat(snapshot.get("id").asLong()).isNotEqualTo(id);
    }
}
