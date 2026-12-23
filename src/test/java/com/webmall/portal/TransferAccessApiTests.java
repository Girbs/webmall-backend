package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may send stock from a branch, who may receive it, and what never crosses a company. */
class TransferAccessApiTests extends PortalApiTestSupport {

    private JsonNode send(String user, long from, long to, long productId, String quantity) throws Exception {
        return json.readTree(mvc.perform(as(post(BASE + "/me/transfers"), user,
                        TransferApiTests.transferBody(from, to, productId, quantity)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void sendingNeedsTheSourceBranchAndReceivingTheDestinationBranch() throws Exception {
        long main = defaultBranchId(OWNER);
        long store = branchIdByCode(OWNER, "DT01");
        long east = branchIdByCode(OWNER, "EAST");
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, main, product, "9", "1");
        stockIn(OWNER, east, product, "9", "1");

        // the manager works in MAIN and DT01 only: cannot send from EAST, can send MAIN to DT01
        mvc.perform(as(post(BASE + "/me/transfers"), MANAGER, TransferApiTests.transferBody(east, store, product, "1")))
                .andExpect(status().isForbidden());
        long toStore = send(MANAGER, main, store, product, "2").get("id").asLong();
        // staff only view
        mvc.perform(as(post(BASE + "/me/transfers"), STAFF, TransferApiTests.transferBody(store, main, product, "1")))
                .andExpect(status().isForbidden());
        assertThat(fetch("/me/transfers/" + toStore, STAFF).get("status").asText()).isEqualTo("IN_TRANSIT");
        mvc.perform(as(post(BASE + "/me/transfers/" + toStore + "/receive"), STAFF, "")).andExpect(status().isForbidden());

        // a transfer towards a branch the manager does not work in cannot be received by the manager
        long toEast = send(OWNER, main, east, product, "1").get("id").asLong();
        mvc.perform(as(post(BASE + "/me/transfers/" + toEast + "/receive"), MANAGER, "")).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/transfers/" + toEast).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
    }

    @Test
    void aTransferNeedsTwoDifferentBranchesOfTheSameCompany() throws Exception {
        long main = defaultBranchId(OWNER);
        long soloBranch = defaultBranchId(SOLO);
        long product = newProduct(OWNER, "UNIT");
        stockIn(OWNER, main, product, "5", "1");
        mvc.perform(as(post(BASE + "/me/transfers"), OWNER, TransferApiTests.transferBody(main, main, product, "1")))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/transfers"), OWNER, TransferApiTests.transferBody(main, soloBranch, product, "1")))
                .andExpect(status().isConflict());
        assertThat(onHand(OWNER, main, product)).isEqualByComparingTo("5");
    }
}
