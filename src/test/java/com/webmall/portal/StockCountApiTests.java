package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A count freezes its branch, snapshots what it holds, and "Balance Stock" corrects the books: shortages leave the
 * oldest lots first, surpluses become a new lot at the average cost. Each test works in its own branch.
 */
class StockCountApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void startingACountSnapshotsTheBranchAndFreezesItsStock() throws Exception {
        long branch = newBranch(OWNER);
        long other = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, product, "5", "1");
        stockIn(OWNER, branch, product, "5", "2");

        JsonNode count = startCount(OWNER, branch);
        long countId = count.get("id").asLong();
        assertThat(count.get("status").asText()).isEqualTo("OPEN");
        assertThat(count.get("reference").asText()).startsWith("CNT-");
        assertThat(count.get("items")).hasSize(1);
        assertThat(count.get("items").get(0).get("systemQuantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(count.get("items").get(0).get("countedQuantity").isNull()).isTrue();

        // one count at a time, and no stock moves in the branch while it is open
        mvc.perform(as(post(BASE + "/me/stock-counts"), OWNER, "{\"branchId\":" + branch + "}"))
                .andExpect(status().isConflict());
        long draft = draft(OWNER, branch, product, "3", "1").get("id").asLong();
        mvc.perform(as(post(BASE + "/me/receptions/" + draft + "/post"), OWNER, "")).andExpect(status().isConflict());
        stockIn(OWNER, other, product, "4", "1");
        mvc.perform(as(post(BASE + "/me/transfers"), OWNER, TransferApiTests.transferBody(branch, other, product, "1")))
                .andExpect(status().isConflict());
        long incoming = json.readTree(mvc.perform(as(post(BASE + "/me/transfers"), OWNER,
                        TransferApiTests.transferBody(other, branch, product, "1")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(as(post(BASE + "/me/transfers/" + incoming + "/receive"), OWNER, "")).andExpect(status().isConflict());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");

        // cancelling frees the branch; the first snapshot keeps what it recorded
        mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/cancel"), OWNER, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(as(post(BASE + "/me/receptions/" + draft + "/post"), OWNER, "")).andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/transfers/" + incoming + "/receive"), OWNER, "")).andExpect(status().isOk());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("14");
        JsonNode first = fetch("/me/stock-counts/" + countId, OWNER);
        assertThat(first.get("items").get(0).get("systemQuantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(startCount(OWNER, branch).get("items").get(0).get("systemQuantity").decimalValue())
                .isEqualByComparingTo("14");
    }

    @Test
    void aShortageLeavesTheOldestLotsFirst() throws Exception {
        long branch = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, product, "5", "1");
        stockIn(OWNER, branch, product, "5", "2");
        long countId = startCount(OWNER, branch).get("id").asLong();

        JsonNode recorded = recordCount(OWNER, countId, countedBody(product, "3"));
        assertThat(recorded.get("items").get(0).get("difference").decimalValue()).isEqualByComparingTo("-7");
        // recording is only a proposal: the books do not change until the stock is balanced
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");

        JsonNode balanced = balanceCount(OWNER, countId);
        assertThat(balanced.get("status").asText()).isEqualTo("BALANCED");
        JsonNode adjustment = balanced.get("adjustment");
        assertThat(adjustment.get("reference").asText()).startsWith("ADJ-");
        JsonNode items = adjustment.get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("kind").asText()).isEqualTo("DEFICIT");
        assertThat(items.get(0).get("quantity").decimalValue()).isEqualByComparingTo("5");
        assertThat(items.get(1).get("quantity").decimalValue()).isEqualByComparingTo("2");
        assertThat(items.get(0).get("sourceStockId").asLong()).isLessThan(items.get(1).get("sourceStockId").asLong());
        // what is left is the newest lot: 3 units at 2.00
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("3");
        assertThat(valueOf(OWNER, branch, product)).isEqualByComparingTo("6");
        JsonNode lots = fetch("/me/inventory/lots?includeEmpty=true&branchId=" + branch, OWNER);
        assertThat(lots.get(1).get("received").decimalValue()).isEqualByComparingTo("5");
        assertThat(lots.get(1).get("deficit").decimalValue()).isEqualByComparingTo("2");
        assertThat(lots.get(1).get("physicalOnHand").decimalValue()).isEqualByComparingTo("3");
        // and the branch can move stock again
        stockIn(OWNER, branch, product, "1", "1");
    }

    @Test
    void aSurplusBecomesANewLotAtTheAverageCostOfTheSnapshot() throws Exception {
        long branch = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, product, "5", "1");
        stockIn(OWNER, branch, product, "5", "3");
        long countId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, countId, countedBody(product, "13"));

        JsonNode item = balanceCount(OWNER, countId).get("adjustment").get("items").get(0);
        assertThat(item.get("kind").asText()).isEqualTo("SURPLUS");
        assertThat(item.get("quantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(item.get("unitCost").decimalValue()).isEqualByComparingTo("2");
        assertThat(item.get("sourceStockId").isNull()).isTrue();
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("13");
        // 5 x 1 + 5 x 3 + 3 x 2
        assertThat(valueOf(OWNER, branch, product)).isEqualByComparingTo("26");
        // the new lot is an ordinary reception line, and its reception says it came from an adjustment
        String source = jdbc.queryForObject("select r.source_type from reception r join reception_line l "
                + "on l.reception_id = r.id where l.id = ?", String.class, item.get("surplusStockId").asLong());
        assertThat(source).isEqualTo("ADJUSTMENT");
    }


    @Test
    void aSurplusOfAProductWithoutStockNeedsACostAndWritesNothingUntilItHasOne() throws Exception {
        long branch = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        long countId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, countId, countedBody(product, "4"));
        int adjustmentsBefore = jdbc.queryForObject("select count(*) from stock_adjustment", Integer.class);

        mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/balance"), OWNER, "")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from stock_adjustment", Integer.class)).isEqualTo(adjustmentsBefore);
        assertThat(fetch("/me/stock-counts/" + countId, OWNER).get("status").asText()).isEqualTo("OPEN");
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("0");

        recordCount(OWNER, countId,
                "{\"items\":[{\"productId\":" + product + ",\"countedQuantity\":4,\"surplusUnitCost\":1.5}]}");
        balanceCount(OWNER, countId);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("4");
        assertThat(valueOf(OWNER, branch, product)).isEqualByComparingTo("6");
    }

    @Test
    void productsThatWereNotCountedAreLeftAloneAndZeroMeansNoneLeft() throws Exception {
        long branch = newBranch(OWNER);
        long counted = newProduct(OWNER, "UNIT");
        long untouched = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, counted, "4", "1");
        stockIn(OWNER, branch, untouched, "6", "1");
        long countId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, countId, countedBody(counted, "0"));
        balanceCount(OWNER, countId);
        assertThat(onHand(OWNER, branch, counted)).isEqualByComparingTo("0");
        assertThat(onHand(OWNER, branch, untouched)).isEqualByComparingTo("6");
    }

    @Test
    void countsFollowTheSameQuantityRulesAsEveryOtherDocument() throws Exception {
        long branch = newBranch(OWNER);
        long pieces = newProduct(OWNER, "UNIT");
        long weighed = newProduct(OWNER, "KILOGRAM");
        stockIn(OWNER, branch, weighed, "2.5", "4");
        long countId = startCount(OWNER, branch).get("id").asLong();
        String items = BASE + "/me/stock-counts/" + countId + "/items";

        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(items), OWNER,
                countedBody(pieces, "2.5"))).andExpect(status().isConflict());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(items), OWNER,
                countedBody(pieces, "-1"))).andExpect(status().isBadRequest());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(items), OWNER,
                "{\"items\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(items), OWNER,
                "{\"items\":[{\"productId\":" + pieces + ",\"countedQuantity\":1},{\"productId\":" + pieces
                        + ",\"countedQuantity\":2}]}")).andExpect(status().isConflict());
        // nothing counted yet: there is nothing to balance
        mvc.perform(as(post(BASE + "/me/stock-counts/" + countId + "/balance"), OWNER, "")).andExpect(status().isConflict());
        // a measured product may have decimals
        recordCount(OWNER, countId, countedBody(weighed, "2.25"));
        balanceCount(OWNER, countId);
        assertThat(onHand(OWNER, branch, weighed)).isEqualByComparingTo("2.25");
    }

    @Test
    void aFinishedCountIsFinal() throws Exception {
        long branch = newBranch(OWNER);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, branch, product, "5", "1");
        long balancedId = startCount(OWNER, branch).get("id").asLong();
        recordCount(OWNER, balancedId, countedBody(product, "4"));
        balanceCount(OWNER, balancedId);
        String balancedItems = BASE + "/me/stock-counts/" + balancedId + "/items";
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(balancedItems), OWNER,
                countedBody(product, "1"))).andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/stock-counts/" + balancedId + "/cancel"), OWNER, ""))
                .andExpect(status().isConflict());

        long cancelledId = startCount(OWNER, branch).get("id").asLong();
        mvc.perform(as(post(BASE + "/me/stock-counts/" + cancelledId + "/cancel"), OWNER, "")).andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/stock-counts/" + cancelledId + "/cancel"), OWNER, "")).andExpect(status().isOk());
        mvc.perform(as(post(BASE + "/me/stock-counts/" + cancelledId + "/balance"), OWNER, ""))
                .andExpect(status().isConflict());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("4");
    }

}
