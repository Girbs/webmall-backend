package com.webmall.portal;

import com.webmall.identity.domain.User;
import com.webmall.identity.repository.UserRepository;
import com.webmall.shared.domain.RecordStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {"WEBMALL_PLATFORM_OWNER_ID=1","WEBMALL_PLATFORM_OWNER_EMAIL=owner@demo.webmall.test",
        "spring.datasource.url=jdbc:h2:mem:platform;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
class PlatformDirectoryTests extends PortalApiTestSupport {
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    static final String ROOT = "/webmall/api/v1/platform";
    static final String BODY = "{\"email\":\"owner@demo.webmall.test\",\"password\":\"test directory login passphrase\"}";

    @Test void requiresExplicitOwnerOverHttpsAndRevokesAccess() throws Exception {
        User owner = users.findByEmailIgnoreCase(OWNER).orElseThrow();
        assertThat(owner.getId()).isEqualTo(1);
        owner.setPasswordHash(encoder.encode("test directory login passphrase"));
        users.saveAndFlush(owner);
        mvc.perform(get(ROOT + "/directory").secure(true).header("X-Mock-User", OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/login").contentType("application/json").content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/login").secure(true).contentType("application/json").content(BODY.replace(OWNER, SOLO)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT + "/login").secure(true).contentType("application/json")
                        .content(BODY.replace("test directory login passphrase", "wrong password")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("configuration verified"))));
        var session = login();
        var result = mvc.perform(get(ROOT + "/directory").secure(true).session(session)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString();
        var data = json.readTree(result);
        assertThat(data.get("companies").size()).isGreaterThanOrEqualTo(2);
        assertThat(data.get("branches").size()).isGreaterThanOrEqualTo(5);
        assertThat(result).doesNotContain("passwordHash","activationHash");
        mvc.perform(post(ROOT + "/logout").secure(true).contentType("application/json").content("{}").session(session))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        var next = login();
        owner = users.findById(1L).orElseThrow();
        owner.setStatus(RecordStatus.INACTIVE);
        users.saveAndFlush(owner);
        mvc.perform(get(ROOT + "/directory").secure(true).session(next)).andExpect(status().isUnauthorized());
    }

    private MockHttpSession login() throws Exception {
        return (MockHttpSession) mvc.perform(post(ROOT + "/login").secure(true).contentType("application/json").content(BODY))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }
}
