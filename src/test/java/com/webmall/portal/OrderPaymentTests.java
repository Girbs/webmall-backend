package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Payment and refunds: recorded once, and units go back on the shelf only when the refund says so. */
class OrderPaymentTests extends OrderApiTestSupport {

    @Test
    void refundingReturnsTheUnitsToTheShelfOnlyWhenAskedTo() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORR", main, 10);
        long first = placeOrder(OWNER, orderBody(main, true, orderLine(item, 4))).get("id").asLong();
        step(OWNER, first, "complete");
        step(OWNER, first, "pay", "{\"method\":\"CASH\"}", 200);
        assertThat(onHand(OWNER, main, item)).isEqualTo(6);

        JsonNode refunded = step(OWNER, first, "refund", "{\"reason\":\"Damaged\",\"restock\":true}", 200);
        assertThat(refunded.get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refunded.get("paymentStatus").asText()).isEqualTo("REFUNDED");
        assertThat(refunded.get("restocked").asBoolean()).isTrue();
        assertThat(onHand(OWNER, main, item)).isEqualTo(10);
        assertThat(movements(OWNER, main, item).get(0).get("type").asText()).isEqualTo("RETURN");

        long second = placeOrder(OWNER, orderBody(main, true, orderLine(item, 2))).get("id").asLong();
        step(OWNER, second, "complete");
        step(OWNER, second, "refund", "{\"reason\":\"Broken\",\"restock\":false}", 200);
        assertThat(onHand(OWNER, main, item)).isEqualTo(8);
        // only a completed order can be refunded, and only once
        step(OWNER, second, "refund", "{\"reason\":\"again\",\"restock\":true}", 409);
    }

    @Test
    void paymentIsRecordedOnceAndNeverOnAClosedOrder() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORP", main, 5);
        long id = placeOrder(OWNER, orderBody(main, false, orderLine(item, 1))).get("id").asLong();
        JsonNode paid = step(OWNER, id, "pay", "{\"method\":\"CARD\"}", 200);
        assertThat(paid.get("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(paid.get("paymentMethod").asText()).isEqualTo("CARD");
        assertThat(paid.get("actions").get("pay").asBoolean()).isFalse();
        step(OWNER, id, "pay", "{\"method\":\"CASH\"}", 409);

        long other = placeOrder(OWNER, orderBody(main, false, orderLine(item, 1))).get("id").asLong();
        reasoned(OWNER, other, "cancel");
        step(OWNER, other, "pay", "{\"method\":\"CASH\"}", 409);
    }

    @Test
    void cancellingAPaidOrderMarksThePaymentRefunded() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORQ", main, 5);
        long id = placeOrder(OWNER, orderBody(main, true, orderLine(item, 1))).get("id").asLong();
        step(OWNER, id, "pay", "{\"method\":\"ONLINE\"}", 200);
        JsonNode cancelled = reasoned(OWNER, id, "cancel");
        assertThat(cancelled.get("paymentStatus").asText()).isEqualTo("REFUNDED");
        assertThat(reserved(main, item)).isZero();
    }
}
