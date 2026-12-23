package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may count, record and balance in which branch, and what never crosses a company. The demo branches are shared
 * by every test class, so a count opened here is always cancelled again in a finally block.
 */
class StockCountAccessApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private void cancelQuietly(String user, long countId) throws Exception {
        mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/cancel"), user, ""));
    }

    @Test
    void startingRecordingAndBalancingEachNeedTheirPermissionInThatBranch() throws Exception {
        long store = branchIdByCode(OWNER, "DT01");
        long east = branchIdByCode(OWNER, "EAST");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, store, product, "6", "1");
        long storeCount = 0;
        long eastCount = 0;
        try {
            // staff may look at the branch they work in, never change it
            mvc.perform(as(post(BASE + "/me/stock-counts"), STAFF, "{\"branchId\":" + store + "}"))
                    .andExpect(status().isForbidden());
            // the manager works in MAIN and DT01, not in EAST
            mvc.perform(as(post(BASE + "/me/stock-counts"), MANAGER, "{\"branchId\":" + east + "}"))
                    .andExpect(status().isForbidden());
            storeCount = startCount(MANAGER, store).get("id").asLong();
            eastCount = startCount(OWNER, east).get("id").asLong();

            // staff: can read the count of their branch, cannot record, balance or cancel it
            assertThat(fetch("/me/stock-counts/" + storeCount, STAFF).get("status").asText()).isEqualTo("OPEN");
            mvc.perform(as(put(BASE + "/me/stock-counts/" + storeCount + "/items"), STAFF, countedBody(product, "1")))
                    .andExpect(status().isForbidden());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + storeCount + "/balance"), STAFF, ""))
                    .andExpect(status().isForbidden());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + storeCount + "/cancel"), STAFF, ""))
                    .andExpect(status().isForbidden());
            // lists only show the branches the person works in
            for (JsonNode count : fetch("/me/stock-counts", STAFF)) {
                assertThat(count.get("branchId").asLong()).isEqualTo(store);
            }
            for (JsonNode count : fetch("/me/stock-counts", MANAGER)) {
                assertThat(count.get("branchId").asLong()).isNotEqualTo(east);
            }

            // the manager cannot touch the count of a branch they do not work in
            mvc.perform(get(BASE + "/me/stock-counts/" + eastCount).header("X-Mock-User", MANAGER))
                    .andExpect(status().isForbidden());
            mvc.perform(get(BASE + "/me/stock-counts/" + eastCount).header("X-Mock-User", STAFF))
                    .andExpect(status().isForbidden());
            mvc.perform(as(put(BASE + "/me/stock-counts/" + eastCount + "/items"), MANAGER, countedBody(product, "1")))
                    .andExpect(status().isForbidden());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + eastCount + "/balance"), MANAGER, ""))
                    .andExpect(status().isForbidden());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + eastCount + "/cancel"), MANAGER, ""))
                    .andExpect(status().isForbidden());

            // in their own branch the manager does all three
            recordCount(MANAGER, storeCount, countedBody(product, "5"));
            assertThat(balanceCount(MANAGER, storeCount).get("status").asText()).isEqualTo("BALANCED");
            assertThat(onHand(OWNER, store, product)).isEqualByComparingTo("5");
        } finally {
            if (storeCount != 0) {
                cancelQuietly(OWNER, storeCount);
            }
            if (eastCount != 0) {
                cancelQuietly(OWNER, eastCount);
            }
        }
    }

    @Test
    void aCompanyNeverSeesOrChangesAnotherCompanysCounts() throws Exception {
        long ownerBranch = newBranch(OWNER);
        long soloBranch = defaultBranchId(SOLO);
        long ownerProduct = newProduct(OWNER, "UNIT");
        long soloProduct = newProduct(SOLO, "UNIT");
        stockIn(OWNER, ownerBranch, ownerProduct, "3", "1");
        long ownerCount = startCount(OWNER, ownerBranch).get("id").asLong();
        long soloCount = 0;
        try {
            // the other company gets "not found", exactly as if the count did not exist
            mvc.perform(get(BASE + "/me/stock-counts/" + ownerCount).header("X-Mock-User", SOLO))
                    .andExpect(status().isNotFound());
            mvc.perform(as(put(BASE + "/me/stock-counts/" + ownerCount + "/items"), SOLO, countedBody(soloProduct, "1")))
                    .andExpect(status().isNotFound());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + ownerCount + "/balance"), SOLO, ""))
                    .andExpect(status().isNotFound());
            mvc.perform(as(post(BASE + "/me/stock-counts/" + ownerCount + "/cancel"), SOLO, ""))
                    .andExpect(status().isNotFound());
            for (JsonNode count : fetch("/me/stock-counts", SOLO)) {
                assertThat(count.get("id").asLong()).isNotEqualTo(ownerCount);
            }

            // the owner cannot count a foreign branch, nor count a foreign product
            mvc.perform(as(post(BASE + "/me/stock-counts"), OWNER, "{\"branchId\":" + soloBranch + "}"))
                    .andExpect(status().isConflict());
            mvc.perform(as(put(BASE + "/me/stock-counts/" + ownerCount + "/items"), OWNER, countedBody(soloProduct, "1")))
                    .andExpect(status().isNotFound());
            assertThat(jdbc.queryForObject("select count(*) from stock_count where branch_id = ? and company_id <> "
                    + "(select company_id from branch where id = ?)", Integer.class, soloBranch, soloBranch)).isZero();

            // each company counts and balances its own stock independently
            soloCount = startCount(SOLO, soloBranch).get("id").asLong();
            recordCount(SOLO, soloCount, "{\"items\":[{\"productId\":" + soloProduct
                    + ",\"countedQuantity\":2,\"surplusUnitCost\":1}]}");
            balanceCount(SOLO, soloCount);
            assertThat(onHand(SOLO, soloBranch, soloProduct)).isEqualByComparingTo("2");
            assertThat(onHand(OWNER, ownerBranch, ownerProduct)).isEqualByComparingTo("3");
        } finally {
            cancelQuietly(OWNER, ownerCount);
            if (soloCount != 0) {
                cancelQuietly(SOLO, soloCount);
            }
        }
    }

}
