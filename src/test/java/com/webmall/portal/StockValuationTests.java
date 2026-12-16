package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.stock.api.StockLineRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Valuation under adjustments and counts, reserved units, sales and returns (the stock side of Orders). */
class StockValuationTests extends InventoryApiTestSupport {

    /** 10 units on hand at the main location, 6.00 each. */
    Item stocked(String prefix) throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = newItem(OWNER, prefix);
        JsonNode reception = createReception(OWNER, receptionBody(main, true, line(item, 10, "5.00", "12.00"),
                expense("TRANSPORT", "10.00", "VALUE")));
        confirm(OWNER, reception.get("id").asLong(), confirmBody("v1", confirmLine(lineId(reception, item), 10, 0)));
        return item;
    }

    void adjust(long location, Item item, long change, String reason) throws Exception {
        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, """
                {"locationId":%d,"variantId":%d,"quantityChange":%d,"reason":"%s"}"""
                .formatted(location, item.id(), change, reason))).andExpect(statusIs(200));
    }

    @Test
    void adjustmentsAndCountsKeepTheAverageAndMoveTheValue() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("VAL");

        adjust(main, item, -2, "DAMAGED");
        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(8);
        assertThat(row.get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");
        assertThat(row.get("stockValue").decimalValue()).isEqualByComparingTo("48");
        assertThat(row.get("damagedLost").asLong()).isEqualTo(2);
        JsonNode loss = movements(OWNER, main, item).get(0);
        assertThat(loss.get("unitCost").decimalValue()).isEqualByComparingTo("6");
        assertThat(loss.get("valueChange").decimalValue()).isEqualByComparingTo("-12");

        adjust(main, item, 1, "FOUND"); // found units come back at the current average
        assertThat(overview(OWNER, main, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");

        mvc.perform(as(post(STOCK + "/counts"), OWNER, """
                {"locationId":%d,"lines":[{"variantId":%d,"countedQuantity":5}]}""".formatted(main, item.id())))
                .andExpect(statusIs(200));
        row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(5);
        assertThat(row.get("stockValue").decimalValue()).isEqualByComparingTo("30");
        assertThat(movements(OWNER, main, item).get(0).get("valueChange").decimalValue())
                .isEqualByComparingTo("-24"); // 4 units short at 6.00
    }

    @Test
    void unitsOfUnknownCostEnterAtTheDeclaredCatalogCost() throws Exception {
        long main = defaultLocationId(OWNER);
        String sku = "DECL-" + SEQ.incrementAndGet();
        String body = """
                {"name":"Declared %s","categoryId":%d,"status":"ACTIVE",
                 "variants":[{"sku":"%s","price":10,"costPrice":4.50}]}""".formatted(sku, leafCategory(), sku);
        JsonNode created = json.readTree(mvc.perform(as(post(BASE + "/me/catalog/products"), OWNER, body))
                .andExpect(statusIs(201)).andReturn().getResponse().getContentAsString());
        Item item = new Item(created.get("variants").get(0).get("id").asLong(), sku);

        adjust(main, item, 4, "FOUND");
        assertThat(overview(OWNER, main, item).get("avgUnitCost").decimalValue()).isEqualByComparingTo("4.50");
        assertThat(overview(OWNER, main, item).get("stockValue").decimalValue()).isEqualByComparingTo("18");
    }

    @Test
    void reservedUnitsStayOnHandButAreNoLongerAvailableAndCannotBeTakenAway() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("RSV");
        asOwner(() -> {
            gateway.reserve(main, "ORDER", 501L, List.of(new StockLineRequest(item.id(), 4L)));
            return null;
        });

        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(10);
        assertThat(row.get("reserved").asLong()).isEqualTo(4);
        assertThat(row.get("available").asLong()).isEqualTo(6);

        // more than is available cannot be promised, and reserved units cannot be adjusted or counted away
        assertThatThrownBy(() -> asOwner(() -> {
            gateway.reserve(main, "ORDER", 502L, List.of(new StockLineRequest(item.id(), 7L)));
            return null;
        })).isInstanceOf(BusinessRuleException.class).hasMessageContaining("6 available");
        mvc.perform(as(post(STOCK + "/adjustments"), OWNER, """
                {"locationId":%d,"variantId":%d,"quantityChange":-7,"reason":"LOST"}""".formatted(main, item.id())))
                .andExpect(statusIs(409));
        mvc.perform(as(post(STOCK + "/counts"), OWNER, """
                {"locationId":%d,"lines":[{"variantId":%d,"countedQuantity":3}]}""".formatted(main, item.id())))
                .andExpect(statusIs(409));
        adjust(main, item, -6, "DAMAGED"); // the free units can still go
        assertThat(overview(OWNER, main, item).get("available").asLong()).isZero();
        assertThat(overview(OWNER, main, item).get("status").asText()).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    void releasingGivesTheUnitsBackAndFulfilmentTurnsThemIntoASale() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("FUL");
        asOwner(() -> {
            gateway.reserve(main, "ORDER", 601L, List.of(new StockLineRequest(item.id(), 3L)));
            gateway.reserve(main, "ORDER", 602L, List.of(new StockLineRequest(item.id(), 2L)));
            return null;
        });
        asOwner(() -> {
            gateway.releaseReservation("ORDER", 601L);
            return null;
        });
        assertThat(overview(OWNER, main, item).get("reserved").asLong()).isEqualTo(2);

        asOwner(() -> {
            gateway.fulfilReservation("ORDER", 602L, "ORD-602");
            gateway.fulfilReservation("ORDER", 602L, "ORD-602"); // a second call finds nothing active: no double sale
            return null;
        });
        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(8);
        assertThat(row.get("reserved").asLong()).isZero();
        assertThat(row.get("sold").asLong()).isEqualTo(2);
        JsonNode sale = movements(OWNER, main, item).get(0);
        assertThat(sale.get("type").asText()).isEqualTo("SALE");
        assertThat(sale.get("sourceType").asText()).isEqualTo("ORDER");
        assertThat(sale.get("sourceId").asLong()).isEqualTo(602);
        assertThat(sale.get("unitCost").decimalValue()).isEqualByComparingTo("6"); // leaves at the average cost
        assertThat(sale.get("valueChange").decimalValue()).isEqualByComparingTo("-12");
    }

    @Test
    void directSalesAndReturnsMoveStockAndTheLedgerCounters() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("POS");
        asOwner(() -> {
            gateway.sell(main, "POS", 1L, "TILL-1", List.of(new StockLineRequest(item.id(), 4L)));
            return null;
        });
        assertThatThrownBy(() -> asOwner(() -> {
            gateway.sell(main, "POS", 2L, "TILL-1", List.of(new StockLineRequest(item.id(), 7L)));
            return null;
        })).isInstanceOf(BusinessRuleException.class);
        asOwner(() -> {
            gateway.returnToStock(main, "POS", 1L, "RET-1", List.of(new StockLineRequest(item.id(), 1L)));
            return null;
        });

        JsonNode row = overview(OWNER, main, item);
        assertThat(row.get("onHand").asLong()).isEqualTo(7);
        assertThat(row.get("sold").asLong()).isEqualTo(4);
        assertThat(row.get("returned").asLong()).isEqualTo(1);
        assertThat(row.get("received").asLong()).isEqualTo(10);
        assertThat(row.get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");
        // received - sold + returned = on hand: the counters are the ledger, so they always add up
        assertThat(10 - 4 + 1).isEqualTo(row.get("onHand").asLong());
    }

    @Test
    void theOverviewFiltersByStatusSearchAndCategory() throws Exception {
        long main = defaultLocationId(OWNER);
        Item healthy = stocked("FLT");
        Item empty = stocked("FLE");
        adjust(main, empty, -10, "LOST");
        Item low = stocked("FLL");
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(STOCK + "/locations/" + main + "/variants/" + low.id() + "/reorder-level"), OWNER,
                "{\"reorderLevel\":12}")).andExpect(statusIs(200));

        assertThat(statusRows("OUT")).contains(empty.sku()).doesNotContain(healthy.sku(), low.sku());
        assertThat(statusRows("LOW")).contains(low.sku()).doesNotContain(healthy.sku(), empty.sku());
        assertThat(statusRows("IN")).contains(healthy.sku()).doesNotContain(empty.sku(), low.sku());
        assertThat(statusRows("ATTENTION")).contains(low.sku()).doesNotContain(healthy.sku());
        assertThat(statusRows("ALL")).contains(healthy.sku(), empty.sku(), low.sku());
        assertThat(fetch("/me/stock/overview?categoryId=" + leafCategory() + "&search=" + healthy.sku(), OWNER)
                .get("content")).hasSize(1);
        assertThat(fetch("/me/stock/overview?categoryId=987654&search=" + healthy.sku(), OWNER).get("content"))
                .isEmpty();
    }

    @Test
    void valuationAddsUpTheStockAtItsAverageCostAndIsHiddenFromStaff() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("VLU"); // 10 x 6.00 = 60.00 at the main location
        JsonNode before = fetch("/me/stock/valuation?locationId=" + main, OWNER);
        JsonNode after;
        adjust(main, item, -4, "LOST"); // 4 x 6.00 leaves
        after = fetch("/me/stock/valuation?locationId=" + main, OWNER);

        assertThat(after.get("currency").asText()).isEqualTo("CAD");
        assertThat(before.get("totalValue").decimalValue().subtract(after.get("totalValue").decimalValue()))
                .isEqualByComparingTo("24");
        assertThat(before.get("totalUnits").asLong() - after.get("totalUnits").asLong()).isEqualTo(4);
        assertThat(after.get("places")).hasSize(1);
        assertThat(after.get("places").get(0).get("locationName").asText()).isNotBlank();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get(STOCK + "/valuation").header("X-Mock-User", STAFF)).andExpect(statusIs(403));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get(STOCK + "/valuation").header("X-Mock-User", MANAGER)).andExpect(statusIs(200));
        assertThat(fetch("/me/stock/valuation", SOLO).get("totalValue").decimalValue()).isEqualByComparingTo("0");
    }

    private String statusRows(String status) throws Exception {
        return fetch("/me/stock/overview?status=" + status + "&search=FL&size=100", OWNER).get("content").toString();
    }
}
