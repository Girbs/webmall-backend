package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Receptions become stock lots when posted; stock is calculated, per branch, and guarded against double posting. */
class ReceptionApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aDraftHoldsNoStockAndPostingCreatesTheLot() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        JsonNode reception = draft(OWNER, branch, product, "10", "2.50");
        assertThat(reception.get("status").asText()).isEqualTo("DRAFT");
        assertThat(reception.get("reference").asText()).startsWith("RCV-");
        assertThat(reception.get("totalCost").decimalValue()).isEqualByComparingTo("25");
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("0");

        mvc.perform(as(post(BASE + "/me/receptions/" + reception.get("id").asLong() + "/post"), OWNER, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");

        JsonNode lots = fetch("/me/inventory/lots?branchId=" + branch, OWNER);
        BigDecimal lotTotal = BigDecimal.ZERO;
        for (JsonNode lot : lots) {
            if (lot.get("productId").asLong() == product) {
                assertThat(lot.get("received").decimalValue()).isEqualByComparingTo("10");
                assertThat(lot.get("unitCost").decimalValue()).isEqualByComparingTo("2.5");
                lotTotal = lotTotal.add(lot.get("onHand").decimalValue());
            }
        }
        // the consolidated figure and the lots always agree: both come from the same ledger
        assertThat(lotTotal).isEqualByComparingTo(onHand(OWNER, branch, product));
    }

    @Test
    void postingTwiceNeverCountsTheStockTwice() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        long id = draft(OWNER, branch, product, "7", "1").get("id").asLong();
        for (int i = 0; i < 3; i++) {
            mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), OWNER, "")).andExpect(status().isOk());
        }
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("7");
    }

    @Test
    void concurrentPostsOfOneReceptionCreateStockOnce() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        long id = draft(OWNER, branch, product, "5", "1").get("id").asLong();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), OWNER, ""))
                        .andReturn().getResponse().getStatus());
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("5");
    }

    @Test
    void authorityIsPerBranchAndStaffCanOnlyRead() throws Exception {
        long main = defaultBranchId(OWNER);
        long store = branchIdByCode(OWNER, "DT01");
        long east = branchIdByCode(OWNER, "EAST");
        long product = newProduct(OWNER, "UNIT");

        // the manager holds RECEPTION_MANAGE in MAIN and DT01, but has no role at all in EAST
        mvc.perform(as(post(BASE + "/me/receptions"), MANAGER, receptionBody(store, product, "3", "1")))
                .andExpect(status().isCreated());
        mvc.perform(as(post(BASE + "/me/receptions"), MANAGER, receptionBody(east, product, "3", "1")))
                .andExpect(status().isForbidden());
        // staff only view
        mvc.perform(as(post(BASE + "/me/receptions"), STAFF, receptionBody(store, product, "3", "1")))
                .andExpect(status().isForbidden());

        JsonNode eastReception = draft(OWNER, east, product, "4", "1");
        JsonNode mainReception = draft(OWNER, main, product, "4", "1");
        // lists and details only show the branches the person works in
        for (JsonNode r : fetch("/me/receptions", STAFF)) {
            assertThat(r.get("branchId").asLong()).isEqualTo(store);
        }
        mvc.perform(get(BASE + "/me/receptions/" + mainReception.get("id").asLong()).header("X-Mock-User", STAFF))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/receptions/" + eastReception.get("id").asLong()).header("X-Mock-User", MANAGER))
                .andExpect(status().isForbidden());
        mvc.perform(as(post(BASE + "/me/receptions/" + eastReception.get("id").asLong() + "/post"), MANAGER, ""))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/inventory/stock?branchId=" + east).header("X-Mock-User", STAFF))
                .andExpect(status().isForbidden());
    }

    @Test
    void aCompanyCannotReceiveAnotherCompanysProductOrBranch() throws Exception {
        long soloBranch = defaultBranchId(SOLO);
        long ownerProduct = newProduct(OWNER, "UNIT");
        long soloProduct = newProduct(SOLO, "UNIT");
        String countSql = "select count(*) from reception where branch_id = ?";
        Integer before = jdbc.queryForObject(countSql, Integer.class, soloBranch);
        // the owner's product in the solo company's branch, and the other way round
        mvc.perform(as(post(BASE + "/me/receptions"), SOLO, receptionBody(soloBranch, ownerProduct, "1", "1")))
                .andExpect(status().isNotFound());
        // the owner has the permission company-wide, but the branch is not theirs: refused, and nothing is written
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(soloBranch, soloProduct, "1", "1")))
                .andExpect(status().isConflict());
        Integer foreign = jdbc.queryForObject("""
                select count(*) from reception r join branch b on b.id = r.branch_id
                where b.id = ? and r.company_id <> b.company_id""", Integer.class, soloBranch);
        assertThat(foreign).isZero();
        assertThat(jdbc.queryForObject(countSql, Integer.class, soloBranch)).isEqualTo(before);
        assertThat(fetch("/me/inventory/lots", OWNER).toString()).doesNotContain("\"productId\":" + soloProduct + ",");
    }

    @Test
    void countableProductsAcceptOnlyWholeQuantitiesButMeasuredOnesDoNot() throws Exception {
        long branch = defaultBranchId(OWNER);
        long pieces = newProduct(OWNER, "UNIT");
        long kilos = newProduct(OWNER, "KILOGRAM");
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(branch, pieces, "2.5", "1")))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(branch, kilos, "2.5", "1")))
                .andExpect(status().isCreated());
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(branch, pieces, "0", "1")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(branch, pieces, "1", "-1")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, "{\"branchId\":" + branch + ",\"lines\":[]}"))
                .andExpect(status().isBadRequest());
    }


    @Test
    void draftsAreEditableButPostedReceptionsAreNot() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        JsonNode created = draft(OWNER, branch, product, "2", "1");
        long id = created.get("id").asLong();
        String edit = "{\"branchId\":" + branch + ",\"version\":" + created.get("version") + ",\"lines\":[{\"productId\":"
                + product + ",\"quantity\":9,\"unitCost\":1}]}";
        mvc.perform(as(put(BASE + "/me/receptions/" + id), OWNER, edit)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].quantity").value(9.0));
        // the stale version is refused
        mvc.perform(as(put(BASE + "/me/receptions/" + id), OWNER, edit)).andExpect(status().isConflict());

        JsonNode posted = json.readTree(mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), OWNER, ""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String late = edit.replace("\"version\":" + created.get("version"), "\"version\":" + posted.get("version"));
        mvc.perform(as(put(BASE + "/me/receptions/" + id), OWNER, late)).andExpect(status().isConflict());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("9");
    }

    @Test
    void cancellingAReceptionRemovesItsStockAndIsRepeatable() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        long id = draft(OWNER, branch, product, "6", "1").get("id").asLong();
        mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), OWNER, "")).andExpect(status().isOk());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("6");

        mvc.perform(as(post(BASE + "/me/receptions/" + id + "/cancel"), OWNER, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(as(post(BASE + "/me/receptions/" + id + "/cancel"), OWNER, "")).andExpect(status().isOk());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("0");
        // a cancelled reception can never be posted back
        mvc.perform(as(post(BASE + "/me/receptions/" + id + "/post"), OWNER, "")).andExpect(status().isConflict());
    }

    @Test
    void anInactiveProductCannotBeReceived() throws Exception {
        long branch = defaultBranchId(OWNER);
        long product = newProduct(OWNER, "UNIT");
        JsonNode current = json.readTree(mvc.perform(get(BASE + "/me/products/" + product).header("X-Mock-User", OWNER))
                .andReturn().getResponse().getContentAsString());
        String off = "{\"sku\":\"X\",\"name\":\"Off\",\"status\":\"INACTIVE\",\"version\":" + current.get("version") + "}";
        mvc.perform(as(put(BASE + "/me/products/" + product), OWNER, off)).andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/receptions"), OWNER, receptionBody(branch, product, "1", "1")))
                .andExpect(status().isConflict());
    }
}

