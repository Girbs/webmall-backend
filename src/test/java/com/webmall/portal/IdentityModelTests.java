package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The User / CompanyUser / UserBranch / Role / PermissionSet model: what is stored where, and what the database enforces. */
class IdentityModelTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theStandardPermissionSetsAreSeeded() {
        assertThat(permissionCount("STANDARD_CUSTOMER")).isEqualTo(1);
        assertThat(permissionCount("STANDARD_COMPANY_OWNER")).isEqualTo(28);
        assertThat(permissionCount("MERCHANT_MANAGER")).isEqualTo(22);
        assertThat(permissionCount("MERCHANT_STAFF")).isEqualTo(11);
        assertThat(jdbc.queryForObject(
                "select audience from permission_set where name = 'STANDARD_COMPANY_OWNER'", String.class))
                .isEqualTo("COMPANY_OWNER");
        assertThat(jdbc.queryForObject(
                "select audience from permission_set where name = 'STANDARD_CUSTOMER'", String.class))
                .isEqualTo("CUSTOMER");
    }

    @Test
    void effectivePermissionsAreReadFromTheDatabase() throws Exception {
        // the owner through the global owner set, employees through the role held at each branch
        for (String email : List.of(OWNER, MANAGER, STAFF)) {
            Set<String> stored = new HashSet<>(jdbc.queryForList("""
                    select p.developer_name from company_user cu
                    join app_user u on u.id = cu.user_id
                    join permission_set_permission psp on psp.permission_set_id = cu.permission_set_id
                    join permission p on p.id = psp.permission_id
                    where u.email = ?
                    union
                    select p.developer_name from company_user cu
                    join app_user u on u.id = cu.user_id
                    join user_branch ub on ub.company_user_id = cu.id
                    join role_permission_set rps on rps.role_id = ub.role_id
                    join permission_set_permission psp on psp.permission_set_id = rps.permission_set_id
                    join permission p on p.id = psp.permission_id
                    where u.email = ?""", String.class, email, email));
            Set<String> served = new HashSet<>();
            fetch("/me/session", email).get("permissions").forEach(p -> served.add(p.asText()));
            assertThat(served).as("permissions of %s", email).isEqualTo(stored).isNotEmpty();
        }
    }

    @Test
    void thePersonIsStoredOnceAndTheCompanyAndTokenLiveOnTheMembership() throws Exception {
        JsonNode session = fetch("/me/session", OWNER);
        Long userId = jdbc.queryForObject("select id from app_user where email = ?", Long.class, OWNER);
        assertThat(session.get("userId").asLong()).isEqualTo(userId);

        Integer removed = jdbc.queryForObject("""
                select count(*) from information_schema.columns where lower(table_name) = 'app_user'
                and lower(column_name) in ('company_id', 'role', 'active', 'access_token', 'full_name')""", Integer.class);
        assertThat(removed).isZero();
        Integer added = jdbc.queryForObject("""
                select count(*) from information_schema.columns where lower(table_name) = 'app_user'
                and lower(column_name) in ('first_name', 'last_name', 'phone', 'identity_provider_id', 'status')""",
                Integer.class);
        assertThat(added).isEqualTo(5);
        assertThat(jdbc.queryForObject("select first_name || ' ' || last_name from app_user where email = ?",
                String.class, OWNER)).isEqualTo("Olivia Owner");

        Long companyId = jdbc.queryForObject(
                "select company_id from company_user where user_id = ?", Long.class, userId);
        assertThat(companyId).isEqualTo(session.get("companyId").asLong());
        assertThat(jdbc.queryForObject("select token from company_user where user_id = ?", String.class, userId))
                .isNotBlank();
    }

    @Test
    void theDatabaseRefusesToAttachAMembershipToABranchOrRoleOfAnotherCompany() throws Exception {
        long managerMembership = jdbc.queryForObject("""
                select cu.id from company_user cu join app_user u on u.id = cu.user_id where u.email = ?""",
                Long.class, MANAGER);
        long managerCompany = fetch("/me/session", MANAGER).get("companyId").asLong();
        long soloCompany = fetch("/me/session", SOLO).get("companyId").asLong();
        long soloBranch = defaultBranchId(SOLO);
        long managerRole = roleId(OWNER, "Manager");
        assertThat(soloCompany).isNotEqualTo(managerCompany);

        String insert = "insert into user_branch (company_user_id, branch_id, company_id, role_id, created_at, updated_at, "
                + "version) values (?, ?, ?, ?, current_timestamp, current_timestamp, 0)";
        // right membership and role, branch of another company
        assertThatThrownBy(() -> jdbc.update(insert, managerMembership, soloBranch, managerCompany, managerRole))
                .isInstanceOf(DataIntegrityViolationException.class);
        // consistent company id, but the membership and the role are not from that company
        assertThatThrownBy(() -> jdbc.update(insert, managerMembership, soloBranch, soloCompany, managerRole))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aMembershipWithoutAnyAuthorityCannotUseThePortal() throws Exception {
        String email = "customer@identity.test";
        long companyId = fetch("/me/session", OWNER).get("companyId").asLong();
        jdbc.update("insert into app_user (email, first_name, last_name, created_at, updated_at, version) "
                + "values (?, 'Cora', 'Customer', current_timestamp, current_timestamp, 0)", email);
        jdbc.update("""
                insert into company_user (user_id, company_id, permission_set_id, status, created_at, updated_at, version)
                select u.id, ?, ps.id, 'ACTIVE', current_timestamp, current_timestamp, 0
                from app_user u, permission_set ps where u.email = ? and ps.name = 'STANDARD_CUSTOMER'""",
                companyId, email);

        mvc.perform(get(BASE + "/me").header("X-Mock-User", email)).andExpect(status().isUnauthorized());
        // and the person is not listed as a team member of the company
        for (JsonNode member : fetch("/me/users", OWNER)) {
            assertThat(member.get("email").asText()).isNotEqualTo(email);
        }
    }

    @Test
    void customerAndOwnerSetsCannotBeCustomOrCompanyAssignable() {
        // a custom set must belong to a company, and a global set must not
        assertThatThrownBy(() -> jdbc.update("""
                insert into permission_set (name, label, is_custom, audience, status, created_at, updated_at, version)
                values ('ORPHAN', 'Orphan', true, 'MERCHANT', 'ACTIVE', current_timestamp, current_timestamp, 0)"""))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a custom set can only be addressed to merchants, never to customers or as an owner set
        long companyId = jdbc.queryForObject("select min(id) from company", Long.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into permission_set (company_id, name, label, is_custom, audience, status, created_at, updated_at,
                    version) values (?, 'SNEAKY', 'Sneaky', true, 'COMPANY_OWNER', 'ACTIVE', current_timestamp,
                    current_timestamp, 0)""", companyId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void registrationStillIssuesTheSameTokenContract() throws Exception {
        // the Salesforce onboarding contract: first-name/last-name split is internal, ownerFullName stays one field
        String body = """
                {"legalName":"Split Ltd","displayName":"Split","merchantType":"INDIVIDUAL","businessCategory":"RETAIL",
                 "email":"split@shop.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
                 "sellsOnline":true,"sellsInStore":false,"offersServices":false,
                 "ownerFullName":"Mary Ann de la Cruz","ownerEmail":"split.owner@shop.test"}""";
        mvc.perform(post(BASE).contentType("application/json").content(body)).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select first_name from app_user where email = ?", String.class,
                "split.owner@shop.test")).isEqualTo("Mary");
        assertThat(jdbc.queryForObject("select last_name from app_user where email = ?", String.class,
                "split.owner@shop.test")).isEqualTo("Ann de la Cruz");
        assertThat(fetch("/me/users", "split.owner@shop.test").get(0).get("fullName").asText())
                .isEqualTo("Mary Ann de la Cruz");
    }

    private int permissionCount(String permissionSetName) {
        Integer count = jdbc.queryForObject("""
                select count(*) from permission_set_permission psp
                join permission_set ps on ps.id = psp.permission_set_id where ps.name = ? and ps.company_id is null""",
                Integer.class, permissionSetName);
        return count == null ? 0 : count;
    }
}

