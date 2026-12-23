package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A shopper orders from a company: the system picks the branch (headquarters first), takes the stock oldest lot first,
 * copies prices and address onto the order, and the shopper never sees branches, lots or costs.
 */
class OrderApiTests extends OrderTestSupport {

    @Test
    void anOrderTakesStockFromTheHeadquartersOldestLotFirstAndCopiesThePrice() throws Exception {
        long company = companyId(OWNER);
        long headquarters = defaultBranchId(OWNER);
        long warehouse = branchIdByCode(OWNER, "WH01");
        long product = pricedProduct(OWNER, "UNIT", "10");
        stockIn(OWNER, headquarters, product, "3", "4");
        stockIn(OWNER, headquarters, product, "5", "6");
        stockIn(OWNER, warehouse, product, "50", "1");
        String shopper = shopper();

        JsonNode placed = order(shopper, orderBody(company, addressOf(shopper), "first", product, "5"), 201);
        assertThat(placed.get("status").asText()).isEqualTo("PLACED");
        assertThat(placed.get("reference").asText()).startsWith("ORD-");
        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("50");
        // the demo company's tax settings are shared by other tests, so only the relation is asserted here
        assertThat(placed.get("total").decimalValue()).isEqualByComparingTo(placed.get("pricesIncludeTax").asBoolean()
                ? placed.get("subtotal").decimalValue()
                : placed.get("subtotal").decimalValue().add(placed.get("taxTotal").decimalValue()));
        assertThat(placed.get("shipTo").get("city").asText()).isEqualTo("Montreal");
        // the shopper sees one line per product, and never a branch, a lot or a cost
        assertThat(placed.get("lines")).hasSize(1);
        assertThat(placed.get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("5");
        assertThat(placed.toString()).doesNotContain("branchId").doesNotContain("stockId").doesNotContain("unitCost");

        // headquarters was offered first: 5 units left it (3 from the oldest lot, 2 from the next); the warehouse is untouched
        assertThat(onHand(OWNER, headquarters, product)).isEqualByComparingTo("3");
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("50");
        JsonNode seen = fetch("/me/orders/" + placed.get("id").asLong(), OWNER);
        assertThat(seen.get("branchId").asLong()).isEqualTo(headquarters);
        assertThat(seen.get("lines")).hasSize(2);
        assertThat(seen.get("lines").get(0).get("quantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(seen.get("lines").get(0).get("unitCost").decimalValue()).isEqualByComparingTo("4");
        assertThat(seen.get("lines").get(1).get("quantity").decimalValue()).isEqualByComparingTo("2");
        assertThat(seen.get("customer").get("email").asText()).isEqualTo(shopper);
        BigDecimal lines = BigDecimal.ZERO;
        for (JsonNode line : seen.get("lines")) {
            lines = lines.add(line.get("lineTotal").decimalValue());
        }
        assertThat(lines).isEqualByComparingTo(placed.get("subtotal").decimalValue());
    }

    @Test
    void whenHeadquartersCannotSupplyEverythingTheNextBranchIsUsedAndNothingIsSplit() throws Exception {
        long company = companyId(OWNER);
        long headquarters = defaultBranchId(OWNER);
        long warehouse = branchIdByCode(OWNER, "WH01");
        long product = pricedProduct(OWNER, "UNIT", "2");
        stockIn(OWNER, headquarters, product, "2", "1");
        stockIn(OWNER, warehouse, product, "10", "1");
        String shopper = shopper();

        // 6 units: headquarters holds only 2, so the whole order comes from the warehouse, never half and half
        JsonNode placed = order(shopper, orderBody(company, addressOf(shopper), null, product, "6"), 201);
        assertThat(fetch("/me/orders/" + placed.get("id").asLong(), OWNER).get("branchId").asLong()).isEqualTo(warehouse);
        assertThat(onHand(OWNER, headquarters, product)).isEqualByComparingTo("2");
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("4");

        // more than any single branch holds: refused, and nothing is reserved anywhere
        order(shopper, orderBody(company, addressOf(shopper), null, product, "7"), 409);
        assertThat(onHand(OWNER, headquarters, product)).isEqualByComparingTo("2");
        assertThat(onHand(OWNER, warehouse, product)).isEqualByComparingTo("4");
    }
}
