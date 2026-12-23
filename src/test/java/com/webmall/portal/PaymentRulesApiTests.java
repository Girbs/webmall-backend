package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who records payments where, what a payment does to cancelling, and what the shopper may see of their payments. */
class PaymentRulesApiTests extends OrderTestSupport {

    private static final String CASH_10 = "{\"method\":\"CASH\",\"amount\":10}";

    private int payStatus(String user, long orderId) throws Exception {
        return mvc.perform(as(post(BASE + "/me/orders/" + orderId + "/payments"), user, CASH_10))
                .andReturn().getResponse().getStatus();
    }

    private long placed(String shopper, long company, long productId, String quantity) throws Exception {
        return order(shopper, orderBody(company, addressOf(shopper), null, productId, quantity), 201).get("id").asLong();
    }

    @Test
    void anOrderWithMoneyReceivedCannotBeCancelledUntilThePaymentIsVoided() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, branch, product, "10", "1");
        String shopper = shopper();
        long id = placed(shopper, company, product, "2");
        long payment = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), OWNER, CASH_10))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();

        shopperAction(shopper, id, "cancel", 409);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
        mvc.perform(as(post(BASE + "/me/payments/" + payment + "/void"), OWNER, "")).andExpect(status().isOk());
        shopperAction(shopper, id, "cancel", 200);
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");
        // a cancelled order takes no more money
        assertThat(payStatus(OWNER, id)).isEqualTo(409);
    }

    @Test
    void recordingAndVoidingNeedPermissionInTheBranchThatFulfilsTheOrder() throws Exception {
        long company = companyId(OWNER);
        long main = defaultBranchId(OWNER);
        long east = branchIdByCode(OWNER, "EAST");
        String shopper = shopper();
        long mainProduct = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, main, mainProduct, "5", "1");
        long eastProduct = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, east, eastProduct, "5", "1");
        long fromMain = placed(shopper, company, mainProduct, "1");
        long fromEast = placed(shopper, company, eastProduct, "1");

        assertThat(payStatus(STAFF, fromMain)).isEqualTo(403);
        assertThat(payStatus(MANAGER, fromEast)).isEqualTo(403);
        assertThat(payStatus(SOLO, fromMain)).isEqualTo(404);
        long payment = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + fromMain + "/payments"), MANAGER, CASH_10))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        long eastPayment = json.readTree(mvc.perform(as(post(BASE + "/me/orders/" + fromEast + "/payments"), OWNER,
                CASH_10)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asLong();

        mvc.perform(as(post(BASE + "/me/payments/" + payment + "/void"), STAFF, "")).andExpect(status().isForbidden());
        mvc.perform(as(post(BASE + "/me/payments/" + eastPayment + "/void"), MANAGER, "")).andExpect(status().isForbidden());
        mvc.perform(as(post(BASE + "/me/payments/" + payment + "/void"), SOLO, "")).andExpect(status().isNotFound());
        // lists and details follow the same branches
        mvc.perform(get(BASE + "/me/payments/" + eastPayment).header("X-Mock-User", MANAGER)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/payments/" + payment).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        for (JsonNode seen : fetch("/me/payments", MANAGER)) {
            assertThat(seen.get("branchId").asLong()).isNotEqualTo(east);
        }
        assertThat(fetch("/me/payments/" + payment, MANAGER).get("amount").decimalValue()).isEqualByComparingTo("10");
    }

    @Test
    void theShopperSeesTheirPaymentsButNeverAnotherShoppersOrStaffNotes() throws Exception {
        long company = companyId(OWNER);
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, branch, product, "5", "1");
        String shopper = shopper();
        String stranger = shopper();
        long id = placed(shopper, company, product, "1");
        mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), OWNER,
                "{\"method\":\"BANK_TRANSFER\",\"amount\":10,\"note\":\"teller 4, staff only\"}"))
                .andExpect(status().isCreated());

        JsonNode mine = json.readTree(mvc.perform(get(ORDERS + "/" + id + "/payments").header("X-Mock-User", shopper))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("method").asText()).isEqualTo("BANK_TRANSFER");
        assertThat(mine.get(0).get("amount").decimalValue()).isEqualByComparingTo("10");
        assertThat(mine.toString()).doesNotContain("note").doesNotContain("branchId").doesNotContain("teller");
        mvc.perform(get(ORDERS + "/" + id + "/payments").header("X-Mock-User", stranger)).andExpect(status().isNotFound());
        mvc.perform(get(ORDERS + "/" + id + "/payments").header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        // the shopper cannot record a payment: that is the company's side
        mvc.perform(as(post(BASE + "/me/orders/" + id + "/payments"), shopper, CASH_10)).andExpect(status().isUnauthorized());
    }

}
