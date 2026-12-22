package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Branch hierarchy rules, user management rules and role/branch scoping. */
class BranchAndUserApiTests extends PortalApiTestSupport {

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
        mvc.perform(as(post(BASE + "/me/branches"), MANAGER,
                        "{\"code\":\"NEW1\",\"name\":\"N\",\"type\":\"STORE\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(patch(BASE + "/me/branches/" + defaultBranchId(OWNER) + "/status"), MANAGER,
                        "{\"active\":false}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCreatesBranchesWithHierarchyRulesEnforced() throws Exception {
        long mainId = defaultBranchId(OWNER);
        mvc.perform(as(post(BASE + "/me/branches"), OWNER,
                        "{\"code\":\"pop-up\",\"name\":\"Pop-up\",\"type\":\"STORE\",\"parentId\":" + mainId + "}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("POP-UP"));
        mvc.perform(as(post(BASE + "/me/branches"), OWNER,
                        "{\"code\":\"POP-UP\",\"name\":\"Dup\",\"type\":\"STORE\"}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/branches"), OWNER,
                        "{\"code\":\"BAD1\",\"name\":\"Bad\",\"type\":\"BRANCH\",\"parentId\":" + mainId + "}"))
                .andExpect(status().isConflict());
        mvc.perform(as(patch(BASE + "/me/branches/" + mainId + "/status"), OWNER, "{\"active\":false}"))
                .andExpect(status().isConflict());
    }

    @Test
    void operatingHoursAreValidated() throws Exception {
        String hours = "[{\"dayOfWeek\":1,\"closed\":false,\"opensAt\":\"18:00\",\"closesAt\":\"09:00\"}]";
        mvc.perform(as(post(BASE + "/me/branches"), OWNER,
                        "{\"code\":\"HRS1\",\"name\":\"Hours\",\"type\":\"STORE\",\"operatingHours\":" + hours + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void lastOwnerCannotBeDemotedAndManagersNeedBranches() throws Exception {
        long ownerId = fetch("/me/session", OWNER).get("userId").asLong();
        long version = 0;
        for (JsonNode user : fetch("/me/users", OWNER)) {
            if (user.get("id").asLong() == ownerId) {
                version = user.get("version").asLong();
            }
        }
        mvc.perform(as(put(BASE + "/me/users/" + ownerId), OWNER,
                        "{\"email\":\"" + OWNER + "\",\"fullName\":\"Olivia\",\"role\":\"MANAGER\","
                                + "\"branchIds\":[" + defaultBranchId(OWNER) + "],\"version\":" + version + "}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/users"), OWNER,
                        "{\"email\":\"new.mgr@demo.webmall.test\",\"fullName\":\"New\",\"role\":\"MANAGER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void usersCannotBeAssignedToAnotherCompaniesBranch() throws Exception {
        long foreignBranch = defaultBranchId(SOLO);
        mvc.perform(as(post(BASE + "/me/users"), OWNER,
                        "{\"email\":\"cross@demo.webmall.test\",\"fullName\":\"Cross\",\"role\":\"STAFF\","
                                + "\"branchIds\":[" + foreignBranch + "]}"))
                .andExpect(status().isConflict());
    }
}
