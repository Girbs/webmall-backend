package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The stock effects of an order: reserve on confirm, leave on completion, give back on cancel. */
class OrderFlowTests extends OrderApiTestSupport {

    @Test
    void confirmingReservesTheUnitsAndCompletingTakesThemOutOfStock() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORF", main, 10);

        JsonNode order = placeOrder(OWNER, orderBody(main, false, orderLine(item, 4)));
        long id = order.get("id").asLong();
        assertThat(order.get("status").asText()).isEqualTo("PENDING");
        assertThat(order.get("reference").asText()).matches("ORD-\\d{4}-\\d{6}");
        assertThat(reserved(main, item)).isZero();

        assertThat(step(OWNER, id, "confirm").get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(reserved(main, item)).isEqualTo(4);
        assertThat(onHand(OWNER, main, item)).isEqualTo(10);
        assertThat(overview(OWNER, main, item).get("available").asLong()).isEqualTo(6);

        assertThat(step(OWNER, id, "pack").get("status").asText()).isEqualTo("PACKED");
        JsonNode done = step(OWNER, id, "complete");
        assertThat(done.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(reserved(main, item)).isZero();
        assertThat(onHand(OWNER, main, item)).isEqualTo(6);

        JsonNode sale = movements(OWNER, main, item).get(0);
        assertThat(sale.get("type").asText()).isEqualTo("SALE");
        assertThat(sale.get("sourceType").asText()).isEqualTo("ORDER");
        assertThat(sale.get("sourceId").asLong()).isEqualTo(id);
        assertThat(sale.get("quantityChange").asLong()).isEqualTo(-4);
        assertThat(overview(OWNER, main, item).get("sold").asLong()).isEqualTo(4);
    }

    @Test
    void creatingWithConfirmReservesInOneStepAndTheHistoryTellsTheStory() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORC", main, 5);
        JsonNode order = placeOrder(OWNER, orderBody(main, true, orderLine(item, 2)));
        assertThat(order.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(reserved(main, item)).isEqualTo(2);
        assertThat(order.get("events").findValuesAsText("type")).containsExactly("CREATED", "CONFIRMED");
        assertThat(order.get("actions").get("pack").asBoolean()).isTrue();
        assertThat(order.get("actions").get("edit").asBoolean()).isFalse();
    }

    @Test
    void cancellingGivesTheReservedUnitsBack() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORX", main, 5);
        long id = placeOrder(OWNER, orderBody(main, true, orderLine(item, 3))).get("id").asLong();
        assertThat(reserved(main, item)).isEqualTo(3);

        JsonNode cancelled = reasoned(OWNER, id, "cancel");
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("Customer changed their mind");
        assertThat(reserved(main, item)).isZero();
        assertThat(onHand(OWNER, main, item)).isEqualTo(5);
        // a cancelled order is final
        step(OWNER, id, "confirm", "{}", 409);
        step(OWNER, id, "complete", "{}", 409);
        step(OWNER, id, "cancel", "{\"reason\":\"again\"}", 409);
    }

    @Test
    void anOrderThatCannotBeCoveredIsNotConfirmedAndReservesNothing() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORS", main, 3);
        mvc.perform(as(post(ORDERS), OWNER, orderBody(main, true, orderLine(item, 4)))).andExpect(statusIs(409));
        assertThat(reserved(main, item)).isZero();

        long id = placeOrder(OWNER, orderBody(main, false, orderLine(item, 4))).get("id").asLong();
        step(OWNER, id, "confirm", "{}", 409);
        assertThat(reserved(main, item)).isZero();
        assertThat(fetch("/me/orders/" + id, OWNER).get("status").asText()).isEqualTo("PENDING");
    }
}
