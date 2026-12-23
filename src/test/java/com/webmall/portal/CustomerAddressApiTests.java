package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Delivery addresses: always the signed-in customer's own, with exactly one active default. */
class CustomerAddressApiTests extends PortalApiTestSupport {

    private static final String ADDRESSES = CustomerApiTests.CUSTOMERS + "/me/addresses";

    private static String addressBody(String label, boolean isDefault, String status, Long version) {
        return "{\"label\":\"" + label + "\",\"recipientName\":\"Sam Shopper\",\"addressLine1\":\"1 Main St\","
                + "\"city\":\"Montreal\",\"region\":\"QC\",\"postalCode\":\"H2X 1Y4\",\"country\":\"CA\","
                + "\"defaultAddress\":" + isDefault + (status == null ? "" : ",\"status\":\"" + status + "\"")
                + (version == null ? "" : ",\"version\":" + version) + "}";
    }

    private JsonNode addAddress(String user, String label, boolean isDefault) throws Exception {
        return json.readTree(mvc.perform(post(ADDRESSES).header("X-Mock-User", user)
                        .contentType(MediaType.APPLICATION_JSON).content(addressBody(label, isDefault, null, null)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode listAddresses(String user) throws Exception {
        return json.readTree(mvc.perform(get(ADDRESSES).header("X-Mock-User", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private String newShopper() throws Exception {
        String email = CustomerApiTests.uniqueEmail();
        mvc.perform(post(CustomerApiTests.CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"fullName\":\"Sam Shopper\"}")).andExpect(status().isCreated());
        return email;
    }

    private static long defaults(JsonNode addresses) {
        long count = 0;
        for (JsonNode address : addresses) {
            if (address.get("defaultAddress").asBoolean()) {
                count++;
            }
        }
        return count;
    }

    @Test
    void theFirstAddressIsTheDefaultAndChoosingAnotherMovesTheFlag() throws Exception {
        String shopper = newShopper();
        JsonNode home = addAddress(shopper, "Home", false);
        assertThat(home.get("defaultAddress").asBoolean()).isTrue();
        JsonNode work = addAddress(shopper, "Work", false);
        assertThat(work.get("defaultAddress").asBoolean()).isFalse();

        JsonNode chosen = addAddress(shopper, "Cottage", true);
        assertThat(chosen.get("defaultAddress").asBoolean()).isTrue();
        JsonNode all = listAddresses(shopper);
        assertThat(all).hasSize(3);
        assertThat(defaults(all)).isEqualTo(1);
        // the default is listed first
        assertThat(all.get(0).get("label").asText()).isEqualTo("Cottage");
    }

    @Test
    void deactivatingTheDefaultHandsItOnAndStaleEditsAreRefused() throws Exception {
        String shopper = newShopper();
        JsonNode home = addAddress(shopper, "Home", true);
        addAddress(shopper, "Work", false);
        String path = ADDRESSES + "/" + home.get("id").asLong();

        mvc.perform(put(path).header("X-Mock-User", shopper).contentType(MediaType.APPLICATION_JSON)
                .content(addressBody("Home", true, "INACTIVE", home.get("version").asLong() + 9)))
                .andExpect(status().isConflict());
        mvc.perform(put(path).header("X-Mock-User", shopper).contentType(MediaType.APPLICATION_JSON)
                .content(addressBody("Home", true, "INACTIVE", home.get("version").asLong()))).andExpect(status().isOk());

        JsonNode all = listAddresses(shopper);
        assertThat(defaults(all)).isEqualTo(1);
        for (JsonNode address : all) {
            if (address.get("defaultAddress").asBoolean()) {
                assertThat(address.get("label").asText()).isEqualTo("Work");
                assertThat(address.get("status").asText()).isEqualTo("ACTIVE");
            }
            if (address.get("label").asText().equals("Home")) {
                assertThat(address.get("status").asText()).isEqualTo("INACTIVE");
                assertThat(address.get("defaultAddress").asBoolean()).isFalse();
            }
        }
    }

    @Test
    void aCustomerNeverSeesOrChangesAnotherCustomersAddresses() throws Exception {
        String first = newShopper();
        String second = newShopper();
        JsonNode firstHome = addAddress(first, "Home", true);
        addAddress(second, "Mine", true);

        // the second shopper's list holds only their own address
        JsonNode theirs = listAddresses(second);
        assertThat(theirs).hasSize(1);
        assertThat(theirs.get(0).get("label").asText()).isEqualTo("Mine");
        // and another customer's address is "not found", exactly as if it did not exist
        mvc.perform(put(ADDRESSES + "/" + firstHome.get("id").asLong()).header("X-Mock-User", second)
                .contentType(MediaType.APPLICATION_JSON)
                .content(addressBody("Hijacked", true, null, firstHome.get("version").asLong())))
                .andExpect(status().isNotFound());
        assertThat(listAddresses(first).get(0).get("label").asText()).isEqualTo("Home");

        // merchants and anonymous callers have no access at all
        mvc.perform(get(ADDRESSES).header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(get(ADDRESSES).header("X-Mock-User", "nobody@customers.test")).andExpect(status().isUnauthorized());
        mvc.perform(post(ADDRESSES).header("X-Mock-User", OWNER).contentType(MediaType.APPLICATION_JSON)
                .content(addressBody("Sneaky", true, null, null))).andExpect(status().isUnauthorized());
    }

    @Test
    void addressRulesAreValidated() throws Exception {
        String shopper = newShopper();
        String missing = "{\"label\":\"Home\",\"recipientName\":\"Sam\",\"city\":\"Montreal\",\"postalCode\":\"H2X\","
                + "\"country\":\"CA\"}";
        mvc.perform(post(ADDRESSES).header("X-Mock-User", shopper).contentType(MediaType.APPLICATION_JSON)
                .content(missing)).andExpect(status().isBadRequest());
        mvc.perform(post(ADDRESSES).header("X-Mock-User", shopper).contentType(MediaType.APPLICATION_JSON)
                .content(addressBody("Home", false, null, null).replace("\"CA\"", "\"Canada\"")))
                .andExpect(status().isBadRequest());
        assertThat(listAddresses(shopper)).isEmpty();
    }

    @Test
    void concurrentAddressesStillLeaveExactlyOneDefault() throws Exception {
        String shopper = newShopper();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                String label = "Address " + i;
                calls.add(() -> mvc.perform(post(ADDRESSES).header("X-Mock-User", shopper)
                        .contentType(MediaType.APPLICATION_JSON).content(addressBody(label, true, null, null)))
                        .andReturn().getResponse().getStatus());
            }
            for (Future<Integer> result : pool.invokeAll(calls)) {
                assertThat(result.get()).isEqualTo(201);
            }
        } finally {
            pool.shutdownNow();
        }
        JsonNode all = listAddresses(shopper);
        assertThat(all).hasSize(5);
        assertThat(defaults(all)).isEqualTo(1);
    }

}
