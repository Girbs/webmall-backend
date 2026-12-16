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

/** Location hierarchy rules, user management rules and role/location scoping. */
class LocationAndUserApiTests extends PortalApiTestSupport {

    @Test
    void staffAndManagersAreLimitedToTheirAssignedLocations() throws Exception {
        assertThat(fetch("/me/locations", STAFF)).hasSize(1);
        assertThat(fetch("/me/locations", MANAGER)).hasSize(2);

        long otherBranch = locationIdByCode(OWNER, "EAST");
        mvc.perform(get(BASE + "/me/locations/" + otherBranch).header("X-Mock-User", MANAGER))
                .andExpect(status().isForbidden());
    }

    @Test
    void permissionsAreEnforcedByTheBackend() throws Exception {
        mvc.perform(get(BASE + "/me/users").header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(as(post(BASE + "/me/locations"), MANAGER,
                        "{\"code\":\"NEW1\",\"name\":\"N\",\"type\":\"STORE\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(patch(BASE + "/me/locations/" + defaultLocationId(OWNER) + "/status"), MANAGER,
                        "{\"active\":false}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCreatesLocationsWithHierarchyRulesEnforced() throws Exception {
        long mainId = defaultLocationId(OWNER);
        mvc.perform(as(post(BASE + "/me/locations"), OWNER,
                        "{\"code\":\"pop-up\",\"name\":\"Pop-up\",\"type\":\"STORE\",\"parentId\":" + mainId + "}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("POP-UP"));
        mvc.perform(as(post(BASE + "/me/locations"), OWNER,
                        "{\"code\":\"POP-UP\",\"name\":\"Dup\",\"type\":\"STORE\"}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/locations"), OWNER,
                        "{\"code\":\"BAD1\",\"name\":\"Bad\",\"type\":\"BRANCH\",\"parentId\":" + mainId + "}"))
                .andExpect(status().isConflict());
        mvc.perform(as(patch(BASE + "/me/locations/" + mainId + "/status"), OWNER, "{\"active\":false}"))
                .andExpect(status().isConflict());
    }

    @Test
    void operatingHoursAreValidated() throws Exception {
        String hours = "[{\"dayOfWeek\":1,\"closed\":false,\"opensAt\":\"18:00\",\"closesAt\":\"09:00\"}]";
        mvc.perform(as(post(BASE + "/me/locations"), OWNER,
                        "{\"code\":\"HRS1\",\"name\":\"Hours\",\"type\":\"STORE\",\"operatingHours\":" + hours + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void lastOwnerCannotBeDemotedAndManagersNeedLocations() throws Exception {
        long ownerId = fetch("/me/session", OWNER).get("userId").asLong();
        long version = 0;
        for (JsonNode user : fetch("/me/users", OWNER)) {
            if (user.get("id").asLong() == ownerId) {
                version = user.get("version").asLong();
            }
        }
        mvc.perform(as(put(BASE + "/me/users/" + ownerId), OWNER,
                        "{\"email\":\"" + OWNER + "\",\"fullName\":\"Olivia\",\"role\":\"MANAGER\","
                                + "\"locationIds\":[" + defaultLocationId(OWNER) + "],\"version\":" + version + "}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/users"), OWNER,
                        "{\"email\":\"new.mgr@demo.webmall.test\",\"fullName\":\"New\",\"role\":\"MANAGER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void usersCannotBeAssignedToAnotherMerchantsLocation() throws Exception {
        long foreignLocation = defaultLocationId(SOLO);
        mvc.perform(as(post(BASE + "/me/users"), OWNER,
                        "{\"email\":\"cross@demo.webmall.test\",\"fullName\":\"Cross\",\"role\":\"STAFF\","
                                + "\"locationIds\":[" + foreignLocation + "]}"))
                .andExpect(status().isConflict());
    }
}
