package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Financial accounts, Money In / Out and transfers: balances come from the books and the books always balance. */
class FinanceAccountTests extends FinanceApiTestSupport {

    @Test
    void newMerchantsGetTheDefaultExpenseCategories() throws Exception {
        assertThat(categoryId(OWNER, "Rent & Occupancy")).isPositive();
        assertThat(categoryId(OWNER, "Bank & Processing Fees")).isPositive();
        assertThat(categoryId(OWNER, "Marketplace Fees")).isPositive();
    }

    @Test
    void anAccountOpensWithItsBalanceAndTheBooksStayBalanced() throws Exception {
        JsonNode bank = openAccount(OWNER, "BANK", "1000.00");
        assertThat(bank.get("balance").decimalValue()).isEqualByComparingTo("1000");
        assertThat(bank.get("openingBalance").decimalValue()).isEqualByComparingTo("1000");
        assertThat(bank.get("ledgerAccountCode").asText()).startsWith("1");
        assertThat(ledgerImbalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void moneyInAndOutMoveTheBalanceAndOverdrawingIsRefused() throws Exception {
        long id = openAccount(OWNER, "BANK", "100.00").get("id").asLong();
        transact(OWNER, id, "OTHER_INCOME", "50.00");
        assertThat(balance(OWNER, id)).isEqualByComparingTo("150");
        long rent = categoryId(OWNER, "Rent & Occupancy");
        transact(OWNER, id, "OPERATING_EXPENSE", "30.00", ",\"categoryId\":" + rent, 201);
        assertThat(balance(OWNER, id)).isEqualByComparingTo("120");
        transact(OWNER, id, "OWNER_WITHDRAWAL", "500.00", null, 409);
        assertThat(balance(OWNER, id)).isEqualByComparingTo("120");
        assertThat(ledgerImbalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void anExpenseNeedsACategoryAndOtherReasonsMustNotHaveOne() throws Exception {
        long id = openAccount(OWNER, "CASH", "100.00").get("id").asLong();
        transact(OWNER, id, "OPERATING_EXPENSE", "10.00", null, 409);
        transact(OWNER, id, "OTHER_INCOME", "10.00", ",\"categoryId\":" + categoryId(OWNER, "Utilities"), 409);
        transact(OWNER, id, "TRANSFER_IN", "10.00", null, 409);
        assertThat(balance(OWNER, id)).isEqualByComparingTo("100");
    }

    @Test
    void aRetriedRequestWithTheSameKeyIsRecordedOnce() throws Exception {
        long id = openAccount(OWNER, "BANK", "0").get("id").asLong();
        String key = ",\"idempotencyKey\":\"" + UUID.randomUUID() + "\"";
        JsonNode first = transact(OWNER, id, "OTHER_INCOME", "40.00", key, 201);
        JsonNode again = transact(OWNER, id, "OTHER_INCOME", "40.00", key, 201);
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(balance(OWNER, id)).isEqualByComparingTo("40");
    }

    @Test
    void aTransferMovesMoneyChargesTheFeeToTheSourceAndCanBeReversed() throws Exception {
        long bank = openAccount(OWNER, "BANK", "500.00").get("id").asLong();
        long cash = openAccount(OWNER, "CASH", "0").get("id").asLong();
        JsonNode legs = transfer(OWNER, bank, cash, "200.00", "2.50", 201);
        assertThat(legs).hasSize(3);
        assertThat(balance(OWNER, bank)).isEqualByComparingTo("297.50");
        assertThat(balance(OWNER, cash)).isEqualByComparingTo("200");
        assertThat(ledgerImbalance()).isEqualByComparingTo(BigDecimal.ZERO);
        transfer(OWNER, bank, bank, "1.00", "0", 409);
        transfer(OWNER, cash, bank, "999.00", "0", 409);

        JsonNode reversed = reverseTransaction(OWNER, legs.get(0).get("id").asLong(), 200);
        assertThat(reversed).hasSize(3);
        assertThat(reversed.get(0).get("status").asText()).isEqualTo("REVERSED");
        assertThat(balance(OWNER, bank)).isEqualByComparingTo("500");
        assertThat(balance(OWNER, cash)).isEqualByComparingTo("0");
        reverseTransaction(OWNER, legs.get(1).get("id").asLong(), 409);
        assertThat(ledgerImbalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void aReversalThatWouldOverdrawTheAccountIsRefused() throws Exception {
        long id = openAccount(OWNER, "BANK", "0").get("id").asLong();
        JsonNode income = transact(OWNER, id, "OTHER_INCOME", "100.00");
        transact(OWNER, id, "OWNER_WITHDRAWAL", "80.00");
        reverseTransaction(OWNER, income.get("id").asLong(), 409);
        assertThat(balance(OWNER, id)).isEqualByComparingTo("20");
    }

    @Test
    void rolesAndLocationsLimitWhoSeesAndChangesTheMoney() throws Exception {
        long east = locationIdByCode(OWNER, "EAST");
        long eastAccount = openAccount(OWNER, "CASH_REGISTER", "50.00", east).get("id").asLong();
        long shared = openAccount(OWNER, "BANK", "10.00").get("id").asLong();
        // a manager sees business-wide accounts but not those of a location they are not assigned to
        assertThat(httpStatus(MANAGER, "/accounts/" + eastAccount)).isEqualTo(404);
        assertThat(httpStatus(MANAGER, "/accounts/" + shared)).isEqualTo(200);
        transact(MANAGER, eastAccount, "OTHER_INCOME", "5.00", null, 404);
        transact(MANAGER, shared, "OTHER_INCOME", "5.00", null, 201);
        // only owners manage the books: create accounts and reverse
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(FINANCE + "/accounts"),
                MANAGER, "{\"name\":\"Nope\",\"type\":\"BANK\",\"openingBalance\":1}")).andExpect(statusIs(403));
        long managerEntry = transact(MANAGER, shared, "OTHER_INCOME", "2.00", null, 201).get("id").asLong();
        reverseTransaction(MANAGER, managerEntry, 403);
        assertThat(balance(OWNER, shared)).isEqualByComparingTo("17");
        reverseTransaction(OWNER, managerEntry, 200);
        assertThat(balance(OWNER, shared)).isEqualByComparingTo("15");
        // staff have no finance access at all
        assertThat(httpStatus(STAFF, "/accounts")).isEqualTo(403);
        transact(STAFF, shared, "OTHER_INCOME", "1.00", null, 403);
    }
}
