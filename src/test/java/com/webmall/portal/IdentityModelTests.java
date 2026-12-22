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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The User / CompanyUser / UserBranch / PermissionSet model: what is stored where, and what the database enforces. */
class IdentityModelTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theStandardPermissionSetsAreSeeded() {
        assertThat(permissionCount("STANDARD_CUSTOMER")).isZero();
        assertThat(permissionCount("STANDARD_COMPANY_OWNER")).isEqualTo(8);
        assertThat(permissionCount("MERCHANT_MANAGER")).isEqualTo(4);
        assertThat(permissionCount("MERCHANT_STAFF")).isEqualTo(2);
    }

    @Test
    void effectivePermissionsAreReadFromThePermissionSetInTheDatabase() throws Exception {
        for (String email : List.of(OWNER, MANAGER, STAFF)) {
            Set<String> stored = new HashSet<>(jdbc.queryForList("""
                    select p.code from company_user cu
                    join app_user u on u.id = cu.user_id
                    join permission_set_permission psp on psp.permission_set_id = cu.permission_set_id
                    join permission p on p.id = psp.permission_id
                    where u.email = ?""", String.class, email));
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

        Integer columns = jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'app_user' and lower(column_name) in ('company_id', 'role', 'active', 'access_token')""",
                Integer.class);
        assertThat(columns).isZero();

        Long companyId = jdbc.queryForObject(
                "select company_id from company_user where user_id = ?", Long.class, userId);
        assertThat(companyId).isEqualTo(session.get("companyId").asLong());
    }

    @Test
    void theDatabaseRefusesToAttachAMembershipToABranchOfAnotherCompany() throws Exception {
        long managerMembership = jdbc.queryForObject("""
                select cu.id from company_user cu join app_user u on u.id = cu.user_id where u.email = ?""",
                Long.class, MANAGER);
        long managerCompany = fetch("/me/session", MANAGER).get("companyId").asLong();
        long soloCompany = fetch("/me/session", SOLO).get("companyId").asLong();
        long soloBranch = defaultBranchId(SOLO);
        assertThat(soloCompany).isNotEqualTo(managerCompany);

        String insert = "insert into user_branch (company_user_id, branch_id, company_id, created_at, updated_at, version) "
                + "values (?, ?, ?, current_timestamp, current_timestamp, 0)";
        // right membership, branch of another company
        assertThatThrownBy(() -> jdbc.update(insert, managerMembership, soloBranch, managerCompany))
                .isInstanceOf(DataIntegrityViolationException.class);
        // consistent company id, but the membership is not from that company
        assertThatThrownBy(() -> jdbc.update(insert, managerMembership, soloBranch, soloCompany))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aMembershipWithoutAPortalRoleCannotUseThePortal() throws Exception {
        String email = "customer@identity.test";
        long companyId = fetch("/me/session", OWNER).get("companyId").asLong();
        jdbc.update("insert into app_user (email, full_name, created_at, updated_at, version) "
                + "values (?, 'Cora Customer', current_timestamp, current_timestamp, 0)", email);
        jdbc.update("""
                insert into company_user (user_id, company_id, permission_set_id, status, created_at, updated_at, version)
                select u.id, ?, ps.id, 'ACTIVE', current_timestamp, current_timestamp, 0
                from app_user u, permission_set ps where u.email = ? and ps.code = 'STANDARD_CUSTOMER'""",
                companyId, email);

        mvc.perform(get(BASE + "/me").header("X-Mock-User", email)).andExpect(status().isUnauthorized());
        // and the person is not listed as a team member of the company
        for (JsonNode member : fetch("/me/users", OWNER)) {
            assertThat(member.get("email").asText()).isNotEqualTo(email);
        }
    }

    private int permissionCount(String permissionSetCode) {
        Integer count = jdbc.queryForObject("""
                select count(*) from permission_set_permission psp
                join permission_set ps on ps.id = psp.permission_set_id where ps.code = ?""",
                Integer.class, permissionSetCode);
        return count == null ? 0 : count;
    }
}
