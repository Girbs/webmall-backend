package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Prices and taxes of an order, what the form may contain, and editing a pending order. */
class OrderRulesTests extends OrderApiTestSupport {

    @Test
    void totalsFollowThePriceAndTheTaxRateOfEachLine() throws Exception {
        long main = defaultLocationId(OWNER);
        Item a = stocked("ORM", main, 10);
        Item b = stocked("ORN", main, 10);
        JsonNode order = placeOrder(OWNER, orderBody(main, false,
                pricedLine(a, 3, "20.00", "10"), pricedLine(b, 1, "5.00", "0")));
        assertThat(order.get("subtotalNet").decimalValue()).isEqualByComparingTo("65.00");
        assertThat(order.get("taxTotal").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("71.00");
        assertThat(order.get("units").asLong()).isEqualTo(4);
        JsonNode first = order.get("lines").get(0);
        assertThat(first.get("lineNet").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(first.get("lineTax").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(first.get("sku").asText()).isEqualTo(a.sku());
    }

    @Test
    void missingPricesAndRatesFallBackToTheCatalogAndTheBusinessDefault() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORD", main, 10);
        BigDecimal rate = fetch("/me", OWNER).get("defaultTaxRate").decimalValue();
        JsonNode order = placeOrder(OWNER, orderBody(main, false, orderLine(item, 2)));
        JsonNode line = order.get("lines").get(0);
        assertThat(line.get("unitPrice").decimalValue()).isEqualByComparingTo("10");
        assertThat(line.get("taxRate").decimalValue()).isEqualByComparingTo(rate);
        assertThat(line.get("lineNet").decimalValue()).isEqualByComparingTo("20");
        assertThat(order.get("currency").asText()).isEqualTo("CAD");
    }

    @Test
    void badFormsAreRefused() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORB", main, 10);
        String twice = orderBody(main, false, orderLine(item, 1), orderLine(item, 2));
        mvc.perform(as(post(ORDERS), OWNER, twice)).andExpect(statusIs(409));
        mvc.perform(as(post(ORDERS), OWNER, deliveryBody(main, null, orderLine(item, 1)))).andExpect(statusIs(409));
        mvc.perform(as(post(ORDERS), OWNER, orderBody(main, false, orderLine(item, 0)))).andExpect(statusIs(400));
        mvc.perform(as(post(ORDERS), OWNER, orderBody(main, false))).andExpect(statusIs(400));
        mvc.perform(as(post(ORDERS), OWNER, orderBody(main, false).replace("Ada Customer", " ")))
                .andExpect(statusIs(400));
        mvc.perform(as(post(ORDERS), OWNER, orderBody(main, false, "{\"variantId\":999999,\"quantity\":1}")))
                .andExpect(statusIs(404));
        JsonNode delivered = placeOrder(OWNER, deliveryBody(main, "1 Main St", orderLine(item, 1)));
        assertThat(delivered.get("fulfilment").asText()).isEqualTo("DELIVERY");
        assertThat(delivered.get("deliveryAddress").asText()).isEqualTo("1 Main St");
    }

    @Test
    void aPendingOrderCanBeEditedButAConfirmedOneCannot() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORE", main, 10);
        Item other = stocked("ORO", main, 10);
        JsonNode order = placeOrder(OWNER, orderBody(main, false, pricedLine(item, 1, "10.00", "0")));
        long id = order.get("id").asLong();
        long version = order.get("version").asLong();

        JsonNode edited = editOrder(OWNER, id, orderBody(main, false, pricedLine(other, 2, "7.50", "0"))
                .replace("\"confirm\"", "\"version\":" + version + ",\"confirm\""), 200);
        assertThat(edited.get("lines")).hasSize(1);
        assertThat(edited.get("lines").get(0).get("sku").asText()).isEqualTo(other.sku());
        assertThat(edited.get("total").decimalValue()).isEqualByComparingTo("15.00");

        // the old version is stale now
        editOrder(OWNER, id, orderBody(main, false, orderLine(item, 1))
                .replace("\"confirm\"", "\"version\":" + version + ",\"confirm\""), 409);

        JsonNode confirmed = editOrder(OWNER, id, orderBody(main, true, orderLine(other, 2)), 200);
        assertThat(confirmed.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(reserved(main, other)).isEqualTo(2);
        editOrder(OWNER, id, orderBody(main, false, orderLine(other, 1)), 409);
        assertThat(reserved(main, other)).isEqualTo(2);
    }

    @Test
    void thePreviewShowsTheSameFiguresAsTheOrderAndStoresNothing() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORW", main, 10);
        String body = orderBody(main, false, pricedLine(item, 3, "20.00", "10"));
        JsonNode before = fetch("/me/orders/stats", OWNER);
        JsonNode preview = json.readTree(mvc.perform(as(post(ORDERS + "/preview"), OWNER, body))
                .andExpect(statusIs(200)).andReturn().getResponse().getContentAsString());
        assertThat(preview.get("total").decimalValue()).isEqualByComparingTo("66.00");
        assertThat(preview.get("taxTotal").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(preview.get("units").asLong()).isEqualTo(3);
        assertThat(preview.get("lines").get(0).get("lineNet").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(fetch("/me/orders/stats", OWNER)).isEqualTo(before);
        assertThat(placeOrder(OWNER, body).get("total").decimalValue()).isEqualByComparingTo("66.00");
        mvc.perform(as(post(ORDERS + "/preview"), STAFF, body)).andExpect(statusIs(403));
    }

    @Test
    void staffCanEditAnOrderWhoseOwnerSetThePriceButCannotChangeThePrice() throws Exception {
        long store = locationIdByCode(OWNER, "DT01");
        Item item = stocked("ORG", store, 10);
        long id = placeOrder(OWNER, orderBody(store, false, pricedLine(item, 1, "7.50", "0"))).get("id").asLong();

        // the same price and rate come back from the form: not a change, so staff may save the new quantity
        JsonNode edited = editOrder(STAFF, id, orderBody(store, false, pricedLine(item, 2, "7.50", "0")), 200);
        assertThat(edited.get("lines").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("7.50");
        assertThat(edited.get("total").decimalValue()).isEqualByComparingTo("15.00");
        // a different price is a change
        editOrder(STAFF, id, orderBody(store, false, pricedLine(item, 2, "1.00", "0")), 403);
        // a price left blank falls back to the catalog price
        JsonNode reset = editOrder(STAFF, id, orderBody(store, false, orderLine(item, 2)), 200);
        assertThat(reset.get("lines").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("10");
    }

    @Test
    void theListFiltersByStatusAndSearchAndTheStatsAddUp() throws Exception {
        long main = defaultLocationId(OWNER);
        Item item = stocked("ORL", main, 10);
        String body = orderBody(main, false, pricedLine(item, 1, "10.00", "0")).replace("Ada Customer", "Zed Zebra");
        long pending = placeOrder(OWNER, body).get("id").asLong();
        long cancelled = placeOrder(OWNER, body).get("id").asLong();
        reasoned(OWNER, cancelled, "cancel");

        JsonNode found = fetch("/me/orders?search=zed zebra&status=PENDING&size=100", OWNER).get("content");
        assertThat(found.findValues("id").stream().map(JsonNode::asLong)).contains(pending).doesNotContain(cancelled);
        JsonNode stats = fetch("/me/orders/stats", OWNER);
        assertThat(stats.get("currency").asText()).isEqualTo("CAD");
        assertThat(stats.get("statuses").findValuesAsText("status")).contains("PENDING", "CANCELLED");
        assertThat(stats.get("unpaidTotal").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("10"));
    }
}
