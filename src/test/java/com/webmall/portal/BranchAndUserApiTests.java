package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Branch rules, employee assignments (branch + role), roles, permission sets and the no-escalation guarantees. */
class BranchAndUserApiTests extends PortalApiTestSupport {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    private JdbcTemplate jdbc;

    /** A brand-new company, so tests that change data never disturb the seeded demo companies. */
    private String registerOwner() throws Exception {
        int n = SEQUENCE.incrementAndGet();
        String email = "owner" + n + "@authz.test";
        String body = "{\"legalName\":\"Authz " + n + " Ltd\",\"displayName\":\"Authz " + n + "\","
                + "\"merchantType\":\"ENTERPRISE\",\"businessCategory\":\"RETAIL\",\"email\":\"shop" + n + "@authz.test\","
                + "\"country\":\"CA\",\"currency\":\"CAD\",\"timezone\":\"America/Toronto\",\"sellsOnline\":true,"
                + "\"sellsInStore\":false,\"offersServices\":false,\"ownerFullName\":\"Olive Owner\",\"ownerEmail\":\""
                + email + "\"}";
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        return email;
    }

    private JsonNode create(String path, String user, String body) throws Exception {
        String response = mvc.perform(as(post(BASE + path), user, body)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response);
    }

    private MockHttpServletRequestBuilder postAs(String path, String user, String body) {
        return as(post(BASE + path), user, body);
    }

    private static String assignment(long branchId, long roleId) {
        return "{\"branchId\":" + branchId + ",\"roleId\":" + roleId + "}";
    }

    @Test
    void staffAndManagersAreLimitedToTheirAssignedBranches() throws Exception {
        assertThat(fetch("/me/branches", STAFF)).hasSize(1);
        assertThat(fetch("/me/branches", MANAGER)).hasSize(2);

        long otherBranch = branchIdByCode(OWNER, "EAST");
        mvc.perform(get(BASE + "/me/branches/" + otherBranch).header("X-Mock-User", MANAGER))
                .andExpect(status().isForbidden());
    }

    @Test
    void permissionsAreEnforcedByTheBackend() throws Exception {
        mvc.perform(get(BASE + "/me/users").header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(postAs("/me/branches", MANAGER, "{\"code\":\"NEW1\",\"name\":\"N\",\"type\":\"RETAIL_STORE\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(patch(BASE + "/me/branches/" + defaultBranchId(OWNER) + "/status"), MANAGER,
                "{\"status\":\"INACTIVE\"}")).andExpect(status().isForbidden());
        // roles and permission sets are company-level administration: never reachable from a branch role
        mvc.perform(get(BASE + "/me/roles").header("X-Mock-User", MANAGER)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/me/permission-sets").header("X-Mock-User", MANAGER)).andExpect(status().isForbidden());
        mvc.perform(postAs("/me/roles", MANAGER, "{\"name\":\"Sneaky\",\"permissionSetIds\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCreatesBranchesWithTheApprovedTypes() throws Exception {
        long mainId = defaultBranchId(OWNER);
        mvc.perform(postAs("/me/branches", OWNER, "{\"code\":\"pop-up\",\"name\":\"Pop-up\",\"type\":\"RETAIL_STORE\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("POP-UP"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(postAs("/me/branches", OWNER, "{\"code\":\"POP-UP\",\"name\":\"Dup\",\"type\":\"RETAIL_STORE\"}"))
                .andExpect(status().isConflict());
        // the old types and the removed hierarchy are gone
        mvc.perform(postAs("/me/branches", OWNER, "{\"code\":\"BAD1\",\"name\":\"Bad\",\"type\":\"STORE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(patch(BASE + "/me/branches/" + mainId + "/status"), OWNER, "{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isConflict());
        assertThat(fetch("/me/branches/" + mainId, OWNER).get("type").asText()).isEqualTo("HEADQUARTERS");
    }

    @Test
    void operatingHoursAreValidated() throws Exception {
        String hours = "[{\"dayOfWeek\":1,\"closed\":false,\"opensAt\":\"18:00\",\"closesAt\":\"09:00\"}]";
        mvc.perform(postAs("/me/branches", OWNER,
                "{\"code\":\"HRS1\",\"name\":\"Hours\",\"type\":\"RETAIL_STORE\",\"operatingHours\":" + hours + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void seededEmployeesHoldCompanyRolesPerBranch() throws Exception {
        Set<String> names = new HashSet<>();
        fetch("/me/roles", OWNER).forEach(r -> names.add(r.get("name").asText()));
        assertThat(names).contains("Manager", "Staff");

        JsonNode manager = fetch("/me/session", MANAGER);
        assertThat(manager.get("owner").asBoolean()).isFalse();
        assertThat(manager.get("branchIds")).hasSize(2);
        manager.get("branchRoles").forEach(r -> assertThat(r.get("roleName").asText()).isEqualTo("Manager"));
        // company-wide authority belongs to the owner only: a branch role never lists any
        assertThat(manager.get("companyPermissions")).isEmpty();
        JsonNode owner = fetch("/me/session", OWNER);
        assertThat(owner.get("owner").asBoolean()).isTrue();
        Set<String> companyWide = new HashSet<>();
        owner.get("companyPermissions").forEach(p -> companyWide.add(p.asText()));
        assertThat(companyWide).contains("BRANCH_CREATE", "COMPANY_MANAGE", "ROLE_MANAGE", "PERMISSION_SET_MANAGE");
    }

    @Test
    void employeeAuthorityComesFromTheRoleHeldAtEachBranch() throws Exception {
        String owner = registerOwner();
        long hq = defaultBranchId(owner);
        long store = create("/me/branches", owner, "{\"code\":\"S1\",\"name\":\"Store\",\"type\":\"RETAIL_STORE\"}")
                .get("id").asLong();
        long staffSet = standardPermissionSetId(owner, "MERCHANT_STAFF");
        long role = create("/me/roles", owner, "{\"name\":\"Cashier\",\"permissionSetIds\":[" + staffSet + "]}")
                .get("id").asLong();
        JsonNode created = create("/me/users", owner, "{\"email\":\"cashier1@authz.test\",\"fullName\":\"Cass Cashier\","
                + "\"assignments\":[" + assignment(store, role) + "]}");
        assertThat(created.get("owner").asBoolean()).isFalse();
        assertThat(created.get("assignments").get(0).get("roleName").asText()).isEqualTo("Cashier");

        String cashier = "cashier1@authz.test";
        JsonNode session = fetch("/me/session", cashier);
        assertThat(session.get("owner").asBoolean()).isFalse();
        assertThat(session.get("branchIds")).hasSize(1);
        assertThat(session.get("branchRoles").get(String.valueOf(store)).get("roleName").asText()).isEqualTo("Cashier");
        assertThat(fetch("/me/branches", cashier)).hasSize(1);
        mvc.perform(get(BASE + "/me/branches/" + hq).header("X-Mock-User", cashier)).andExpect(status().isForbidden());
        // the activation token is a credential: no view of the team ever carries it
        assertThat(fetch("/me/users", owner).toString()).doesNotContain("token");
    }

    @Test
    void usersCannotBeAssignedToAnotherCompaniesBranchOrRole() throws Exception {
        long foreignBranch = defaultBranchId(SOLO);
        long staff = roleId(OWNER, "Staff");
        mvc.perform(postAs("/me/users", OWNER, "{\"email\":\"cross@demo.webmall.test\",\"fullName\":\"Cross\","
                + "\"assignments\":[" + assignment(foreignBranch, staff) + "]}")).andExpect(status().isConflict());
    }


    @Test
    void aGrantorCannotBundleOrAssignMoreThanTheyHold() throws Exception {
        String owner = registerOwner();
        long store = create("/me/branches", owner, "{\"code\":\"S1\",\"name\":\"Store\",\"type\":\"RETAIL_STORE\"}")
                .get("id").asLong();
        long managerSet = standardPermissionSetId(owner, "MERCHANT_MANAGER");
        long staffSet = standardPermissionSetId(owner, "MERCHANT_STAFF");
        long managerRole = create("/me/roles", owner, "{\"name\":\"Lead\",\"permissionSetIds\":[" + managerSet + "]}")
                .get("id").asLong();
        long staffRole = create("/me/roles", owner, "{\"name\":\"Clerk\",\"permissionSetIds\":[" + staffSet + "]}")
                .get("id").asLong();
        create("/me/users", owner, "{\"email\":\"lead1@authz.test\",\"fullName\":\"Lee Lead\",\"assignments\":["
                + assignment(store, managerRole) + "]}");
        String lead = "lead1@authz.test";

        // a branch-level employee never administers roles or permission sets, and Manager has no USER_MANAGE
        mvc.perform(postAs("/me/users", lead, "{\"email\":\"x1@authz.test\",\"fullName\":\"X\",\"assignments\":["
                + assignment(store, staffRole) + "]}")).andExpect(status().isForbidden());

        // the owner-only set is never offered and can never be bundled into a role
        long ownerSet = jdbc.queryForObject(
                "select id from permission_set where name = 'STANDARD_COMPANY_OWNER'", Long.class);
        for (JsonNode set : fetch("/me/permission-sets", owner)) {
            assertThat(set.get("name").asText()).isNotEqualTo("STANDARD_COMPANY_OWNER");
            assertThat(set.get("audience").asText()).isEqualTo("MERCHANT");
        }
        mvc.perform(postAs("/me/roles", owner, "{\"name\":\"Boss\",\"permissionSetIds\":[" + ownerSet + "]}"))
                .andExpect(status().isConflict());

        // a delegated administrator may assign roles only up to what they hold themselves
        long adminSet = create("/me/permission-sets", owner, "{\"name\":\"team admin\",\"label\":\"Team admin\","
                + "\"permissions\":[\"COMPANY_VIEW\",\"BRANCH_VIEW\",\"USER_VIEW\",\"USER_MANAGE\",\"PRODUCT_VIEW\",\"SUPPLIER_VIEW\",\"RECEPTION_VIEW\",\"INVENTORY_VIEW\",\"TRANSFER_VIEW\",\"STOCK_COUNT_VIEW\",\"ORDER_VIEW\",\"SHIPMENT_VIEW\",\"PAYMENT_VIEW\"]}").get("id").asLong();
        long adminRole = create("/me/roles", owner, "{\"name\":\"Team admin\",\"permissionSetIds\":[" + adminSet + "]}")
                .get("id").asLong();
        create("/me/users", owner, "{\"email\":\"admin1@authz.test\",\"fullName\":\"Ada Admin\",\"assignments\":["
                + assignment(store, adminRole) + "]}");
        String admin = "admin1@authz.test";
        // Staff (company, branch, product and supplier viewing) is a subset of what the admin holds: allowed
        mvc.perform(postAs("/me/users", admin, "{\"email\":\"clerk1@authz.test\",\"fullName\":\"Cleo Clerk\","
                + "\"assignments\":[" + assignment(store, staffRole) + "]}")).andExpect(status().isCreated());
        // Lead carries BRANCH_UPDATE, which the admin does not hold: refused, nothing is created
        mvc.perform(postAs("/me/users", admin, "{\"email\":\"lead2@authz.test\",\"fullName\":\"Lou Lead\","
                + "\"assignments\":[" + assignment(store, managerRole) + "]}")).andExpect(status().isForbidden());
        assertThat(fetch("/me/users", owner).toString()).doesNotContain("lead2@authz.test");
        // and the admin cannot create roles or permission sets: that is company-level administration
        mvc.perform(postAs("/me/roles", admin, "{\"name\":\"Mine\",\"permissionSetIds\":[" + staffSet + "]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void permissionSetsAreCompanyScopedAndStandardOnesAreReadOnly() throws Exception {
        String owner = registerOwner();
        JsonNode created = create("/me/permission-sets", owner, "{\"name\":\"stock viewer\",\"label\":\"Stock viewer\","
                + "\"permissions\":[\"BRANCH_VIEW\",\"COMPANY_VIEW\"]}");
        assertThat(created.get("custom").asBoolean()).isTrue();
        assertThat(created.get("name").asText()).isEqualTo("STOCK_VIEWER");
        assertThat(created.get("permissions")).hasSize(2);

        // another company never sees it
        assertThat(fetch("/me/permission-sets", OWNER).toString()).doesNotContain("STOCK_VIEWER");
        // a permission that does not exist cannot be invented
        mvc.perform(postAs("/me/permission-sets", owner, "{\"name\":\"x\",\"label\":\"X\","
                + "\"permissions\":[\"DELETE_EVERYTHING\"]}")).andExpect(status().isConflict());
        // standard sets cannot be edited through the company API
        long standard = standardPermissionSetId(owner, "MERCHANT_STAFF");
        mvc.perform(as(put(BASE + "/me/permission-sets/" + standard), owner, "{\"name\":\"MERCHANT_STAFF\","
                + "\"label\":\"Hacked\",\"permissions\":[],\"version\":0}")).andExpect(status().isNotFound());
    }

    @Test
    void lastOwnerCannotBeDeactivatedAndEmployeesNeedABranch() throws Exception {
        long ownerId = fetch("/me/session", OWNER).get("userId").asLong();
        long version = 0;
        for (JsonNode user : fetch("/me/users", OWNER)) {
            if (user.get("id").asLong() == ownerId) {
                version = user.get("version").asLong();
            }
        }
        mvc.perform(as(put(BASE + "/me/users/" + ownerId), OWNER, "{\"email\":\"" + OWNER + "\",\"fullName\":\"Olivia\","
                + "\"status\":\"INACTIVE\",\"assignments\":[],\"version\":" + version + "}"))
                .andExpect(status().isConflict());
        mvc.perform(postAs("/me/users", OWNER, "{\"email\":\"new.mgr@demo.webmall.test\",\"fullName\":\"New\","
                + "\"assignments\":[]}")).andExpect(status().isConflict());
    }
}

