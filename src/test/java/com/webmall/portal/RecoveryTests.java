package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:recover;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
class RecoveryTests extends PortalApiTestSupport {
    @MockBean RecoveryMail mail;
    @Autowired JdbcTemplate db;
    static final String EMAIL = "recover+shop@partner.test";
    static final String PASSWORD = "aB3x9Pq7";
    static final String ROOT = "/webmall/api/v1/access/";

    private void request(String email) throws Exception {
        var response = mvc.perform(post(ROOT + "forgot-password").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("email", email))))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        assertThat(response.getContentAsString()).isEmpty();
    }

    private int reset(String token, String password) throws Exception {
        return mvc.perform(post(ROOT + "reset-password").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("token", token, "password", password))))
                .andReturn().getResponse().getStatus();
    }

    @Test void changeRequiresCurrentPasswordAndRevokesSessionsAndResetLink() throws Exception {
        when(mail.enabled()).thenReturn(true);
        String email = "change@partner.test";
        onboard("""
                {"legalName":"Change Ltd","displayName":"Change","merchantType":"ENTERPRISE","businessCategory":"RETAIL",
                 "email":"change@partner.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
                 "sellsOnline":true,"ownerFullName":"Pat Partner","ownerEmail":"change@partner.test"}""");
        String old = "test only passphrase for onboarding";
        var login = post(BASE + "/login").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("email", email, "password", old)));
        var first = (MockHttpSession) mvc.perform(login).andReturn().getRequest().getSession(false);
        var second = (MockHttpSession) mvc.perform(login).andReturn().getRequest().getSession(false);
        request(email);
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(3000)).invitation(eq(email), token.capture());
        String body = json.writeValueAsString(Map.of("currentPassword", old, "newPassword", PASSWORD));
        var change = post(BASE + "/me/password").secure(true).contentType("application/json");
        mvc.perform(change.content(body).header("X-Mock-User", email)).andExpect(status().isUnauthorized());
        mvc.perform(change.session(first).content(body.replace(old, "incorrect"))).andExpect(status().isForbidden());
        mvc.perform(change.session(first).content(body.replace(PASSWORD, old))).andExpect(status().isConflict());
        mvc.perform(change.session(first).content(body)).andExpect(status().isNoContent());
        assertThat(first.isInvalid()).isTrue();
        mvc.perform(get(BASE + "/me/session").secure(true).session(second)).andExpect(status().isUnauthorized());
        assertThat(reset(token.getValue(), PASSWORD)).isEqualTo(401);
        mvc.perform(login).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/login").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isNoContent());
        verify(mail).confirmation(email);
    }

    @Test void recoveryRotatesLinksAndInvalidatesSessions() throws Exception {
        when(mail.enabled()).thenReturn(true);
        onboard("""
                {"legalName":"Recovery Ltd","displayName":"Recovery","merchantType":"ENTERPRISE","businessCategory":"RETAIL",
                 "email":"recover@partner.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
                 "sellsOnline":true,"ownerFullName":"Pat Partner","ownerEmail":"recover+shop@partner.test"}""");
        String credentials = json.writeValueAsString(Map.of("email", EMAIL, "password", "test only passphrase for onboarding"));
        var login = post(BASE + "/login").secure(true).contentType("application/json").content(credentials);
        var session = (MockHttpSession) mvc.perform(login).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        request("absent@example.test");
        request(EMAIL);
        var tokens = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(3000)).invitation(eq(EMAIL), tokens.capture());
        String first = tokens.getValue();
        assertThat(first).hasSize(43);
        assertThat(db.queryForObject("select reset_hash from app_user where email=?", String.class, EMAIL)).hasSize(64);
        db.update("update app_user set reset_expires_at=current_timestamp where email=?", EMAIL);
        assertThat(reset(first, PASSWORD)).isEqualTo(401);
        request(EMAIL);
        verify(mail, timeout(3000).times(2)).invitation(eq(EMAIL), tokens.capture());
        String second = tokens.getValue();
        assertThat(second).isNotEqualTo(first);
        assertThat(reset(first, PASSWORD)).isEqualTo(401);
        assertThat(reset(second, "aB3x9Pq")).isEqualTo(409);
        mvc.perform(get(BASE + "/me/session").secure(true).session(session)).andExpect(status().isOk());
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> submit = () -> reset(second, PASSWORD);
            var firstAttempt = pool.submit(submit);
            var otherAttempt = pool.submit(submit);
            assertThat(java.util.List.of(firstAttempt.get(), otherAttempt.get())).containsExactlyInAnyOrder(204, 401);
        } finally {
            pool.shutdownNow();
        }
        verify(mail).confirmation(EMAIL);
        assertThat(reset(second, PASSWORD)).isEqualTo(401);
        mvc.perform(get(BASE + "/me/session").secure(true).session(session)).andExpect(status().isUnauthorized());
        mvc.perform(login).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/login").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("email", EMAIL, "password", PASSWORD))))
                .andExpect(status().isNoContent());
    }
}
