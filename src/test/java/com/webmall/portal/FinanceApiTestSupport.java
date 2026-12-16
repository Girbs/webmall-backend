package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.finance.repository.JournalEntryRepository;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Helpers for the finance tests: accounts with a known balance, money movements and the ledger invariant. */
abstract class FinanceApiTestSupport extends InventoryApiTestSupport {

    static final String FINANCE = BASE + "/me/finance";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    protected JournalEntryRepository journal;

    /** Every test builds its own account (unique name), so balances never depend on other tests. */
    JsonNode openAccount(String user, String type, String opening) throws Exception {
        return openAccount(user, type, opening, null);
    }

    JsonNode openAccount(String user, String type, String opening, Long locationId) throws Exception {
        String body = """
                {"name":"Test %s %d","type":"%s","openingBalance":%s,"locationId":%s}"""
                .formatted(type, SEQUENCE.incrementAndGet(), type, opening, locationId);
        return json.readTree(mvc.perform(as(post(FINANCE + "/accounts"), user, body))
                .andExpect(statusIs(201)).andReturn().getResponse().getContentAsString());
    }

    JsonNode account(String user, long id) throws Exception {
        return fetch("/me/finance/accounts/" + id, user);
    }

    BigDecimal balance(String user, long id) throws Exception {
        return account(user, id).get("balance").decimalValue();
    }

    /** Money In / Money Out; {@code extra} is a JSON fragment such as {@code ,"categoryId":3}. */
    JsonNode transact(String user, long accountId, String reason, String amount, String extra, int expected)
            throws Exception {
        String body = "{\"accountId\":%d,\"reason\":\"%s\",\"amount\":%s%s}".formatted(accountId, reason, amount,
                extra == null ? "" : extra);
        return json.readTree(mvc.perform(as(post(FINANCE + "/transactions"), user, body))
                .andExpect(statusIs(expected)).andReturn().getResponse().getContentAsString());
    }

    JsonNode transact(String user, long accountId, String reason, String amount) throws Exception {
        return transact(user, accountId, reason, amount, null, 201);
    }

    JsonNode transfer(String user, long from, long to, String amount, String fee, int expected) throws Exception {
        String body = "{\"fromAccountId\":%d,\"toAccountId\":%d,\"amount\":%s,\"fee\":%s}".formatted(from, to,
                amount, fee);
        return json.readTree(mvc.perform(as(post(FINANCE + "/transactions/transfers"), user, body))
                .andExpect(statusIs(expected)).andReturn().getResponse().getContentAsString());
    }

    JsonNode reverseTransaction(String user, long id, int expected) throws Exception {
        return json.readTree(mvc.perform(as(post(FINANCE + "/transactions/" + id + "/reverse"), user,
                "{\"reason\":\"Entered by mistake\"}")).andExpect(statusIs(expected)).andReturn().getResponse()
                .getContentAsString());
    }

    long categoryId(String user, String name) throws Exception {
        for (JsonNode category : fetch("/me/finance/expense-categories", user)) {
            if (name.equals(category.get("name").asText())) {
                return category.get("id").asLong();
            }
        }
        throw new IllegalStateException("No expense category " + name);
    }

    JsonNode update(String user, String path, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(put(FINANCE + path), user, body)).andExpect(statusIs(expected))
                .andReturn().getResponse().getContentAsString());
    }

    int httpStatus(String user, String path) throws Exception {
        return mvc.perform(get(FINANCE + path).header("X-Mock-User", user)).andReturn().getResponse().getStatus();
    }

    /** The books must always balance: total debits minus total credits of the demo merchant is exactly zero. */
    BigDecimal ledgerImbalance() throws Exception {
        return journal.unbalancedAmount(fetch("/me", OWNER).get("id").asLong());
    }
}
