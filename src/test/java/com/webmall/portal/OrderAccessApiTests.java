package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who sees and cancels which orders: branch authority for the company, ownership for the shopper, and tenants apart. */
class OrderAccessApiTests extends OrderTestSupport {

    private void companyCancel(String user, long orderId, int expected) throws Exception {
        mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/cancel"), user, "")).andExpect(status().is(expected));
    }

    @Test
    void companyStaffSeeAndCancelOnlyTheOrdersOfTheirOwnBranches() throws Exception {
        long company = companyId(OWNER);
        long main = defaultBranchId(OWNER);
        long store = branchIdByCode(OWNER, "DT01");
        long east = branchIdByCode(OWNER, "EAST");
        String shopper = shopper();
        long address = addressOf(shopper);

        long eastProduct = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, east, eastProduct, "5", "1");
        long storeProduct = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, store, storeProduct, "5", "1");
        long mainProduct = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, main, mainProduct, "5", "1");
        long fromEast = order(shopper, orderBody(company, address, null, eastProduct, "1"), 201).get("id").asLong();
        long fromStore = order(shopper, orderBody(company, address, null, storeProduct, "1"), 201).get("id").asLong();
        long fromMain = order(shopper, orderBody(company, address, null, mainProduct, "1"), 201).get("id").asLong();
        assertThat(fetch("/me/orders/" + fromEast, OWNER).get("branchId").asLong()).isEqualTo(east);
        assertThat(fetch("/me/orders/" + fromStore, OWNER).get("branchId").asLong()).isEqualTo(store);

        // the manager works in MAIN and DT01 (not EAST); staff only in DT01 and may only look
        assertThat(fetch("/me/orders/" + fromMain, MANAGER).get("id").asLong()).isEqualTo(fromMain);
        mvc.perform(get(BASE + "/me/orders/" + fromEast).header("X-Mock-User", MANAGER)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/orders/" + fromMain).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        assertThat(fetch("/me/orders/" + fromStore, STAFF).get("id").asLong()).isEqualTo(fromStore);
        for (JsonNode seen : fetch("/me/orders", STAFF)) {
            assertThat(seen.get("branchId").asLong()).isEqualTo(store);
        }
        for (JsonNode seen : fetch("/me/orders", MANAGER)) {
            assertThat(seen.get("branchId").asLong()).isNotEqualTo(east);
        }

        var scoped = fetch("/me/dashboard", STAFF);
        assertThat(scoped.get("store").isNull()).isTrue();
        assertThat(scoped.get("registrations").isNull()).isTrue();
        for (JsonNode event : scoped.get("recent")) {
            if ("Order placed".equals(event.path("kind").asText()))
                assertThat(event.path("id").asLong()).isEqualTo(fromStore);
        }
        for (String report : java.util.List.of("/dashboard", "/orders/summary", "/inventory/summary", "/payments/summary")) {
            mvc.perform(get(BASE + "/me" + report + "?branchId=" + east).header("X-Mock-User", MANAGER))
                    .andExpect(status().isForbidden());
        }
        for (JsonNode row : fetch("/me/orders/summary", STAFF)) {
            assertThat(row.get("branchId").asLong()).isEqualTo(store);
        }
        companyCancel(STAFF, fromStore, 403);
        companyCancel(MANAGER, fromEast, 403);
        companyCancel(MANAGER, fromStore, 200);
        assertThat(onHand(OWNER, store, storeProduct)).isEqualByComparingTo("5");
        // the company only learns who ordered through the order
        assertThat(fetch("/me/orders/" + fromMain, MANAGER).get("customer").get("email").asText()).isEqualTo(shopper);
    }

    @Test
    void aShopperSeesOnlyTheirOwnOrdersAndOnlyTheirOwnAddresses() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, branch, product, "10", "1");
        String first = shopper();
        String second = shopper();
        long firstOrder = order(first, orderBody(company, addressOf(first), null, product, "2"), 201).get("id").asLong();

        // the second shopper cannot read or cancel it, and cannot ship to the first shopper's address
        mvc.perform(get(ORDERS + "/" + firstOrder).header("X-Mock-User", second)).andExpect(status().isNotFound());
        shopperAction(second, firstOrder, "cancel", 404);
        assertThat(placeStatus(second, orderBody(company, addressOf(first), null, product, "1"))).isEqualTo(404);
        mvc.perform(get(ORDERS).header("X-Mock-User", second)).andExpect(status().isOk());
        assertThat(json.readTree(mvc.perform(get(ORDERS).header("X-Mock-User", second)).andReturn().getResponse()
                .getContentAsString())).isEmpty();
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
    }

    @Test
    void merchantsAndShoppersHaveSeparateApisAndAnotherCompanyCannotSeeTheOrder() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "3");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long id = order(shopper, orderBody(company, addressOf(shopper), null, product, "1"), 201).get("id").asLong();

        mvc.perform(get(ORDERS).header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        assertThat(placeStatus(OWNER, orderBody(company, 1, null, product, "1"))).isEqualTo(401);
        mvc.perform(get(BASE + "/me/orders").header("X-Mock-User", shopper)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/me/orders/" + id).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        companyCancel(SOLO, id, 404);
        for (JsonNode seen : fetch("/me/orders", SOLO)) {
            assertThat(seen.get("id").asLong()).isNotEqualTo(id);
        }
    }
}
