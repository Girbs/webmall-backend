package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A customer is a shopper of the platform: no company, one basic permission (purchase), and only their own data. */
class CustomerApiTests extends PortalApiTestSupport {

    static final String CUSTOMERS = "/webmall/api/v1/customers";
    static final String SEEDED = "customer@demo.webmall.test";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    private JdbcTemplate jdbc;

    static String uniqueEmail() {
        return "shopper" + SEQUENCE.incrementAndGet() + "@customers.test";
    }

    JsonNode customerFetch(String path, String user) throws Exception {
        return json.readTree(mvc.perform(get(CUSTOMERS + path).header("X-Mock-User", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    JsonNode registerCustomer(String email) throws Exception {
        String body = "{\"email\":\"" + email + "\",\"fullName\":\"Sam Shopper\",\"phone\":\"+1 514 555 0111\"}";
        return json.readTree(mvc.perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void aCustomerBelongsToNoCompanyAndHoldsOnlyThePurchasePermission() throws Exception {
        JsonNode me = customerFetch("/me", SEEDED);
        assertThat(me.get("email").asText()).isEqualTo(SEEDED);
        assertThat(me.get("permissions")).hasSize(1);
        assertThat(me.get("permissions").get(0).asText()).isEqualTo("ORDER_PLACE");

        // nothing ties the customer to a company: no membership, and no company column on the customer tables
        assertThat(jdbc.queryForObject("select count(*) from company_user cu join app_user u on u.id = cu.user_id "
                + "where u.email = ?", Integer.class, SEEDED)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where "
                + "lower(table_name) in ('customer', 'customer_address') and lower(column_name) = 'company_id'",
                Integer.class)).isZero();

        // the two worlds are apart: a shopper has no merchant portal, and an owner is not a shopper
        mvc.perform(get(BASE + "/me").header("X-Mock-User", SEEDED)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/me/session").header("X-Mock-User", SEEDED)).andExpect(status().isUnauthorized());
        mvc.perform(get(CUSTOMERS + "/me").header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(get(CUSTOMERS + "/me/addresses").header("X-Mock-User", STAFF)).andExpect(status().isUnauthorized());
    }

    @Test
    void theCustomerPermissionCanNeverBeGivenToAMerchantRole() throws Exception {
        for (JsonNode permission : fetch("/me/permissions", OWNER)) {
            assertThat(permission.get("developerName").asText()).isNotEqualTo("ORDER_PLACE");
        }
        mvc.perform(as(post(BASE + "/me/permission-sets"), OWNER,
                "{\"name\":\"shopper-like\",\"label\":\"Shopper like\",\"permissions\":[\"ORDER_PLACE\"]}"))
                .andExpect(status().isConflict());
        // and the database keeps customers on CUSTOMER sets only
        Long merchantSet = jdbc.queryForObject("select id from permission_set where name = 'MERCHANT_MANAGER'", Long.class);
        Long userId = jdbc.queryForObject("select id from app_user where email = ?", Long.class, MANAGER);
        assertThatThrownBy(() -> jdbc.update("insert into customer (user_id, permission_set_id, created_at, "
                + "updated_at, version) values (?, ?, current_timestamp, current_timestamp, 0)", userId, merchantSet))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void registrationIsPublicCreatesOneCustomerAndRefusesRegisteredEmails() throws Exception {
        String email = uniqueEmail();
        JsonNode created = registerCustomer(email.toUpperCase());
        assertThat(created.get("email").asText()).isEqualTo(email);
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("permissions").get(0).asText()).isEqualTo("ORDER_PLACE");
        assertThat(customerFetch("/me", email).get("fullName").asText()).isEqualTo("Sam Shopper");
        assertThat(jdbc.queryForObject("select count(*) from customer c join app_user u on u.id = c.user_id "
                + "where u.email = ?", Integer.class, email)).isEqualTo(1);

        String taken = "{\"email\":\"%s\",\"fullName\":\"Again\"}";
        for (String used : new String[]{email, SEEDED, OWNER, MANAGER}) {
            mvc.perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON).content(taken.formatted(used)))
                    .andExpect(status().isConflict());
        }
        mvc.perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\",\"fullName\":\"X\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(CUSTOMERS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + uniqueEmail() + "\",\"fullName\":\" \"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aCustomerEditsOnlyTheirOwnProfileAndAStaleVersionIsRefused() throws Exception {
        String email = uniqueEmail();
        JsonNode created = registerCustomer(email);
        String update = "{\"fullName\":\"Samantha Shopper\",\"phone\":\"\",\"version\":%d}";
        long version = created.get("version").asLong();

        mvc.perform(put(CUSTOMERS + "/me").header("X-Mock-User", email).contentType(MediaType.APPLICATION_JSON)
                .content(update.formatted(version + 50))).andExpect(status().isConflict());
        JsonNode updated = json.readTree(mvc.perform(put(CUSTOMERS + "/me").header("X-Mock-User", email)
                        .contentType(MediaType.APPLICATION_JSON).content(update.formatted(version)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(updated.get("fullName").asText()).isEqualTo("Samantha Shopper");
        assertThat(updated.get("phone").isNull()).isTrue();
        assertThat(updated.get("version").asLong()).isGreaterThan(version);
        // the email, the status and the permissions are not editable by the customer
        assertThat(updated.get("email").asText()).isEqualTo(email);
        assertThat(updated.get("permissions")).hasSize(1);
        // another shopper is unaffected
        assertThat(customerFetch("/me", SEEDED).get("fullName").asText()).isEqualTo("Cora Customer");
    }

}
