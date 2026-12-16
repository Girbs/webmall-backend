package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.stock.api.StockLineRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A reception is one document with many items. Its status decides whether the items exist in Inventory, every item
 * says what it is (category, unit, prices, availability) and the seller gets one 360 degree view of the money.
 */
class ReceptionOverviewTests extends InventoryApiTestSupport {

    private long lineOf(JsonNode reception, Item item) {
        return lineId(reception, item);
    }

    @Test
    void theStatusOfTheReceptionDecidesWhetherItsItemsAreInInventory() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "VIS");

        JsonNode draft = createReception(OWNER, receptionBody(main, false, line(item, 5, "5.00", "12.00"), ""));
        assertThat(draft.get("inInventory").asBoolean()).isFalse();
        assertThat(overview(OWNER, main, item)).isNull(); // a draft is paperwork only

        long id = draft.get("id").asLong();
        JsonNode pending = json.readTree(mvc.perform(as(post(RECEPTIONS + "/" + id + "/submit"), OWNER, "{}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(pending.get("inInventory").asBoolean()).isTrue();
        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("status").asText()).isEqualTo("EXPECTED");
        assertThat(row.get("pending").asLong()).isEqualTo(5);
        assertThat(row.get("onHand").asLong()).isZero();
        assertThat(fetch("/me/stock/overview?status=INCOMING&search=" + item.sku(), OWNER).get("content")).hasSize(1);
        assertThat(fetch("/me/stock/overview?status=OUT&search=" + item.sku(), OWNER).get("content")).isEmpty();

        JsonNode partly = confirm(OWNER, id, confirmBody("v1", confirmLine(lineOf(pending, item), 2, 0)));
        assertThat(partly.get("status").asText()).isEqualTo("PARTIALLY_RECEIVED");
        row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(2);
        assertThat(row.get("pending").asLong()).isEqualTo(3);
        assertThat(row.get("status").asText()).isEqualTo("IN_STOCK");

        confirm(OWNER, id, confirmBody("v2", confirmLine(lineOf(pending, item), 3, 0)));
        row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(5);
        assertThat(row.get("pending").asLong()).isZero();
        assertThat(row.get("expectedFrom")).isEmpty();
    }

    @Test
    void aCancelledReceptionLeavesNoTraceInInventory() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, "CNX");
        JsonNode pending = createReception(OWNER, receptionBody(main, true, line(item, 4, "5.00", "12.00"), ""));
        assertThat(overview(OWNER, main, item).get("pending").asLong()).isEqualTo(4);

        mvc.perform(as(post(RECEPTIONS + "/" + pending.get("id").asLong() + "/cancel"), OWNER,
                "{\"reason\":\"supplier cancelled\"}")).andExpect(status().isOk());
        assertThat(overview(OWNER, main, item)).isNull();
        assertThat(fetch("/me/receptions/" + pending.get("id").asLong(), OWNER).get("inInventory").asBoolean())
                .isFalse();
    }

    @Test
    void everyItemOfTheReceptionDescribesItselfAndShowsItsAvailability() throws Exception {
        long main = defaultLocationId(OWNER);
        Item a = newItem(OWNER, "DSA");
        Item b = newItem(OWNER, "DSB");
        // 10 of A already on the shelf, 3 of them reserved: available 7
        JsonNode first = createReception(OWNER, receptionBody(main, true, line(a, 10, "4.00", "10.00"), ""));
        confirm(OWNER, first.get("id").asLong(), confirmBody("pre", confirmLine(lineId(first, a), 10, 0)));
        asOwner(() -> {
            gateway.reserve(main, "ORDER", 9001L, List.of(new StockLineRequest(a.id(), 3L)));
            return null;
        });

        JsonNode second = createReception(OWNER, receptionBody(main, true,
                line(a, 5, "4.00", "10.00") + "," + line(b, 2, "20.00", "50.00"), ""));
        JsonNode lines = fetch("/me/receptions/" + second.get("id").asLong(), OWNER).get("lines");
        JsonNode lineA = lines.get(0);
        assertThat(lineA.get("categoryName").asText()).isEqualTo("Fashion");
        assertThat(lineA.get("subCategoryName").asText()).isEqualTo("Men");
        assertThat(lineA.get("unitOfMeasure").asText()).isEqualTo("UNIT");
        assertThat(lineA.get("onHand").asLong()).isEqualTo(10);
        assertThat(lineA.get("reserved").asLong()).isEqualTo(3);
        assertThat(lineA.get("available").asLong()).isEqualTo(7);
        assertThat(lineA.get("pendingQuantity").asLong()).isEqualTo(5);
        assertThat(lineA.get("listPrice").decimalValue()).isEqualByComparingTo("10");
        assertThat(lineA.get("unitPrice").decimalValue()).isEqualByComparingTo("4");
        JsonNode lineB = lines.get(1);
        assertThat(lineB.get("onHand").asLong()).isZero();
        assertThat(lineB.get("available").asLong()).isZero();
        assertThat(lineB.get("pendingQuantity").asLong()).isEqualTo(2);
    }

    @Test
    void theUnitOfMeasureComesFromTheProductAndStaysOnTheReceptionLine() throws Exception {
        long main = defaultLocationId(OWNER);
        String sku = "UOM-" + SEQ.incrementAndGet();
        String body = """
                {"name":"Rice %s","categoryId":%d,"status":"ACTIVE","unitOfMeasure":"KG",
                 "variants":[{"sku":"%s","price":3}]}""".formatted(sku, leafCategory(), sku);
        JsonNode product = json.readTree(mvc.perform(as(post(BASE + "/me/catalog/products"), OWNER, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(product.get("unitOfMeasure").asText()).isEqualTo("KG");
        Item rice = new Item(product.get("variants").get(0).get("id").asLong(), sku);

        JsonNode reception = createReception(OWNER, receptionBody(main, true, line(rice, 25, "1.50", "3.00"), ""));
        assertThat(reception.get("lines").get(0).get("unitOfMeasure").asText()).isEqualTo("KG");
        assertThat(overview(OWNER, main, rice).get("unitOfMeasure").asText()).isEqualTo("KG");
    }

    @Test
    void theSellerGetsOneOverviewOfTheMoneyOfAReception() throws Exception {
        long main = defaultLocationId(OWNER);
        Item a = newItem(OWNER, "MNA");
        Item b = newItem(OWNER, "MNB");
        // Prices exclude tax in the demo business, so the 15 % tax is added on top of the selling price.
        // purchase 10 x 5 + 20 x 10 = 250; transport 20 + customs 30 = 50 other fees; landed 300
        // expected sales 10 x 12 + 20 x 25 = 620 before tax; tax 15 % = 93; commission 5 % of 620 = 31
        String lines = lineTaxed(a, 10, "5.00", "12.00", "15") + "," + lineTaxed(b, 20, "10.00", "25.00", "15");
        String expenses = expense("TRANSPORT", "20.00", "VALUE") + "," + expense("CUSTOMS", "30.00", "QUANTITY");
        String body = receptionBody(main, true, lines, expenses).replace("\"submit\":true",
                "\"submit\":true,\"commissionRate\":5,\"paymentFeeRate\":0");
        JsonNode reception = createReception(OWNER, body);

        JsonNode money = reception.get("financials");
        assertThat(money.get("purchaseTotal").decimalValue()).isEqualByComparingTo("250");
        assertThat(money.get("expensesTotal").decimalValue()).isEqualByComparingTo("50");
        assertThat(money.get("landedTotal").decimalValue()).isEqualByComparingTo("300");
        assertThat(money.get("revenueBeforeTax").decimalValue()).isEqualByComparingTo("620");
        assertThat(money.get("taxCollected").decimalValue()).isEqualByComparingTo("93");
        assertThat(money.get("commission").decimalValue()).isEqualByComparingTo("31");
        // net = expected sales - purchase - other fees - commission = 620 - 250 - 50 - 31 = 289
        assertThat(money.get("netContribution").decimalValue()).isEqualByComparingTo("289");

        // the extra costs are totalled per kind, and every item carries its own share of the money
        JsonNode kinds = reception.get("expenseTotals");
        assertThat(kinds).hasSize(2);
        assertThat(kinds.toString()).contains("TRANSPORT").contains("CUSTOMS");
        JsonNode first = reception.get("lines").get(0);
        assertThat(first.get("purchaseTotal").decimalValue()).isEqualByComparingTo("50");
        assertThat(first.get("expectedSales").decimalValue()).isEqualByComparingTo("120");
        assertThat(first.get("taxAmount").decimalValue()).isEqualByComparingTo("18");
        BigDecimal linesNet = BigDecimal.ZERO;
        for (JsonNode line : reception.get("lines")) {
            linesNet = linesNet.add(line.get("netTotal").decimalValue());
        }
        assertThat(linesNet).isEqualByComparingTo(money.get("netContribution").decimalValue());
    }

    private String lineTaxed(Item item, long quantity, String unitPrice, String listPrice, String taxRate) {
        return """
                {"variantId":%d,"expectedQuantity":%d,"unitPrice":%s,"listPrice":%s,"taxRate":%s}"""
                .formatted(item.id(), quantity, unitPrice, listPrice, taxRate);
    }
}

