package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A reception through its whole life: paperwork, partial deliveries, landed cost and the weighted average. */
class ReceptionLifecycleTests extends InventoryApiTestSupport {

    @Test
    void twoDeliveriesPostStockAtLandedCostAndASecondReceptionBlendsTheAverage() throws Exception {
        long main = defaultLocationId(OWNER);
        Item a = newItem(OWNER, "LCA");
        Item b = newItem(OWNER, "LCB");
        // A: 10 x 5.00, B: 10 x 15.00, transport 40.00 spread by value (10 for A, 30 for B)
        String body = receptionBody(main, true, line(a, 10, "5.00", "12.00") + "," + line(b, 10, "15.00", "30.00"),
                expense("TRANSPORT", "40.00", "VALUE"));

        JsonNode preview = json.readTree(mvc.perform(as(post(RECEPTIONS + "/preview"), OWNER, body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(preview.get("landedTotal").decimalValue()).isEqualByComparingTo("240");

        JsonNode reception = createReception(OWNER, body);
        long id = reception.get("id").asLong();
        assertThat(reception.get("reference").asText()).matches("RCV-\\d{4}-\\d{6}");
        assertThat(reception.get("status").asText()).isEqualTo("PENDING");
        assertThat(reception.get("financials").get("landedTotal").decimalValue()).isEqualByComparingTo("240");
        assertThat(reception.get("financials").get("marginPercent").decimalValue()).isEqualByComparingTo("42.86");
        assertThat(onHand(OWNER, main, a)).isZero(); // paperwork alone never moves stock
        // ... but a reception confirmed with the supplier makes its items exist in Inventory as awaited units
        JsonNode awaited = overview(OWNER, main, a);
        assertThat(awaited.get("onHand").asLong()).isZero();
        assertThat(awaited.get("pending").asLong()).isEqualTo(10);
        assertThat(awaited.get("status").asText()).isEqualTo("EXPECTED");
        assertThat(awaited.get("expectedFrom").get(0).get("reference").asText()).isEqualTo(reception.get("reference").asText());

        // first delivery: 6 of A and all of B
        JsonNode first = confirm(OWNER, id, confirmBody("d1", confirmLine(lineId(reception, a), 6, 0),
                confirmLine(lineId(reception, b), 10, 0)));
        assertThat(first.get("status").asText()).isEqualTo("PARTIALLY_RECEIVED");
        assertThat(first.get("pendingUnits").asLong()).isEqualTo(4);
        JsonNode rowA = overview(OWNER, main, a);
        assertThat(rowA.get("onHand").asLong()).isEqualTo(6);
        assertThat(rowA.get("pending").asLong()).isEqualTo(4);
        assertThat(rowA.get("received").asLong()).isEqualTo(6);
        assertThat(rowA.get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");     // (50 + 10) / 10
        assertThat(rowA.get("stockValue").decimalValue()).isEqualByComparingTo("36");
        assertThat(overview(OWNER, main, b).get("avgUnitCost").decimalValue()).isEqualByComparingTo("18");

        // second delivery completes the reception at the SAME unit cost
        JsonNode second = confirm(OWNER, id, confirmBody("d2", confirmLine(lineId(reception, a), 4, 0)));
        assertThat(second.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(second.get("pendingUnits").asLong()).isZero();
        assertThat(second.get("postings")).hasSize(2);
        assertThat(overview(OWNER, main, a).get("avgUnitCost").decimalValue()).isEqualByComparingTo("6");
        assertThat(overview(OWNER, main, a).get("pending").asLong()).isZero();

        // a later purchase at another price blends into the weighted average: (10 x 6 + 10 x 8) / 20 = 7
        JsonNode later = createReception(OWNER, receptionBody(main, true, line(a, 10, "8.00", "12.00"), ""));
        confirm(OWNER, later.get("id").asLong(), confirmBody("x1", confirmLine(lineId(later, a), 10, 0)));
        JsonNode blended = overview(OWNER, main, a);
        assertThat(blended.get("onHand").asLong()).isEqualTo(20);
        assertThat(blended.get("avgUnitCost").decimalValue()).isEqualByComparingTo("7");
        assertThat(blended.get("stockValue").decimalValue()).isEqualByComparingTo("140");

        // every movement names its document and the cost it carried
        JsonNode newest = movements(OWNER, main, a).get(0);
        assertThat(newest.get("type").asText()).isEqualTo("RECEIPT");
        assertThat(newest.get("sourceType").asText()).isEqualTo("RECEPTION");
        assertThat(newest.get("sourceId").asLong()).isEqualTo(later.get("id").asLong());
        assertThat(newest.get("unitCost").decimalValue()).isEqualByComparingTo("8");
        assertThat(newest.get("valueChange").decimalValue()).isEqualByComparingTo("80");

        // the history of the first reception tells the story
        JsonNode events = fetch("/me/receptions/" + id, OWNER).get("events");
        assertThat(events.toString()).contains("CREATED").contains("RECEIVED").contains("Reception complete");
    }

    @Test
    void rejectedUnitsNeverEnterStockAndDoNotInflateTheCostOfTheGoodOnes() throws Exception {
        long main = defaultLocationId(OWNER);
        Item a = newItem(OWNER, "LCR");
        // 10 x 5.00 + 20.00 expenses = 7.00 a unit; 8 arrive, 2 are refused at the dock
        JsonNode reception = createReception(OWNER, receptionBody(main, true, line(a, 10, "5.00", "12.00"),
                expense("CUSTOMS", "20.00", "VALUE")));
        JsonNode done = confirm(OWNER, reception.get("id").asLong(),
                confirmBody("r1", confirmLine(lineId(reception, a), 8, 2)));

        assertThat(done.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(done.get("rejectedUnits").asLong()).isEqualTo(2);
        assertThat(onHand(OWNER, main, a)).isEqualTo(8);
        JsonNode row = overview(OWNER, main, a);
        assertThat(row.get("avgUnitCost").decimalValue()).isEqualByComparingTo("7");
        assertThat(row.get("stockValue").decimalValue()).isEqualByComparingTo("56");
        assertThat(done.get("financials").get("unabsorbedExpenses").decimalValue()).isEqualByComparingTo("4");
    }
}
