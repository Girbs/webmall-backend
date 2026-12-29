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
    @org.springframework.boot.test.mock.mockito.MockBean com.webmall.identity.service.RecoveryMail mail;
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
        String path=ROOT+"/companies/"+data.get("companies").get(0).get("id").asLong();
        mvc.perform(get(path).secure(true).header("X-Mock-User",OWNER)).andExpect(status().isUnauthorized());
        var detail=json.readTree(mvc.perform(get(path).secure(true).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        mvc.perform(post(path+"/members/99999999").secure(true).session(session).contentType("application/json")
                .content("{\"version\":0,\"status\":\"INACTIVE\"}")).andExpect(status().isConflict());
        long version=detail.at("/company/version").asLong();
        String body="""
            {"version":%d,"code":"SERVICES","status":"%s","startAt":"2020-01-01T00:00:00Z","endAt":"%s"}
            """;
        String future="2099-01-01T00:00:00Z";
        String first=body.formatted(version,"ACTIVE",future);
        assertThat(detail.path("licenses").toString()).doesNotContain("ENTERTAINMENT");
        mvc.perform(post(path+"/licenses").secure(true).session(session).contentType("application/json")
                .content(first.replace("SERVICES","ENTERTAINMENT"))).andExpect(status().is4xxClientError());
        mvc.perform(post(path+"/licenses").secure(true).header("X-Mock-User",OWNER)
                .contentType("application/json").content(first)).andExpect(status().isUnauthorized());
        for (String state : java.util.List.of("ACTIVE","SUSPENDED","EXPIRED","REVOKED")) {
            boolean expired=state.equals("EXPIRED");
            mvc.perform(post(path+"/licenses").secure(true).session(session).contentType("application/json")
                    .content(body.formatted(version++,expired?"ACTIVE":state,expired?"2021-01-01T00:00:00Z":future)))
                    .andExpect(status().isOk());
            mvc.perform(get(path).secure(true).session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.licenses[?(@.code == 'SERVICES')].effective")
                            .value(org.hamcrest.Matchers.contains(state.equals("ACTIVE"))));
        }
        mvc.perform(post(path+"/licenses").secure(true).session(session).contentType("application/json")
                .content(first)).andExpect(status().isConflict());
        mvc.perform(post(path+"/governance").secure(true).session(session).contentType("application/json").content("""
                {"version":%d,"verified":true,"categories":["MUSIC"],"status":"SUSPENDED"}
                """.formatted(version))).andExpect(status().isOk());
        mvc.perform(get(path).secure(true).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true)).andExpect(jsonPath("$.company.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.history.length()").value(5));
        mvc.perform(post(ROOT + "/logout").secure(true).contentType("application/json").content("{}").session(session))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        var next = login();
        org.mockito.Mockito.when(mail.enabled()).thenReturn(true);
        for (String email : java.util.List.of(SOLO, OWNER)) {
            mvc.perform(post(ROOT+"/forgot-password").secure(true).contentType("application/json")
                    .content(json.writeValueAsBytes(java.util.Map.of("email",email)))).andExpect(status().isAccepted());
        }
        var token=org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(mail,org.mockito.Mockito.timeout(4000)).platformInvitation(org.mockito.Mockito.eq(OWNER),token.capture());
        String replacement="new platform password for test";
        String payload=json.writeValueAsString(java.util.Map.of("token",token.getValue(),"password",replacement));
        mvc.perform(post(ROOT+"/reset-password").secure(true).contentType("application/json").content(payload))
                .andExpect(status().isNoContent());
        mvc.perform(post(ROOT+"/reset-password").secure(true).contentType("application/json").content(payload))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT+"/directory").secure(true).session(next)).andExpect(status().isUnauthorized());
        next=(MockHttpSession)mvc.perform(post(ROOT+"/login").secure(true).contentType("application/json")
                .content(BODY.replace("test directory login passphrase",replacement)))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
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
