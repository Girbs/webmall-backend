package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccessLinkApiTests extends PortalApiTestSupport {
    @Autowired JdbcTemplate db;
    private static final String PASSWORD = "a long test passphrase ".repeat(4);

    @Test void portalRequiresActivatedOwnerAndFreshSession() throws Exception {
        var issued = issue(request("portalowner"));
        String body = json.writeValueAsString(java.util.Map.of("email", "portalowner@partner.test", "password", PASSWORD));
        var login = post(BASE + "/login").secure(true).contentType("application/json").content(body);
        mvc.perform(login).andExpect(status().isUnauthorized());
        mvc.perform(activation(issued.get("activationToken").asText(), PASSWORD)).andExpect(status().isNoContent());
        var session = (org.springframework.mock.web.MockHttpSession) mvc.perform(login)
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        var response = mvc.perform(get(BASE + "/me/session").secure(true).session(session))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsString()).get("companyId")).isEqualTo(issued.get("companyId"));
        mvc.perform(get(BASE + "/me/session").secure(true).session(session).header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/logout").secure(true).session(session).contentType("application/json").content("{}"))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
    }

    private String request(String name) {
        return """
            {"legalName":"%1$s Ltd","displayName":"%1$s","merchantType":"ENTERPRISE","businessCategory":"RETAIL",
             "email":"%1$s@partner.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":true,"ownerFullName":"Pat Partner","ownerEmail":"%1$s@partner.test"}""".formatted(name);
    }

    private JsonNode issue(String body) throws Exception {
        var result = mvc.perform(provision(body)).andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(result.getContentAsString());
    }

    private void inspect(String token, int status) throws Exception {
        mvc.perform(post("/webmall/api/v1/access/resolve").secure(true).contentType("application/json")
                .content(json.writeValueAsBytes(java.util.Map.of("activationToken", token))))
                .andExpect(status().is(status));
    }

    @Test void integrationRequiresTlsAndAuthenticationBeforeParsing() throws Exception {
        mvc.perform(post(BASE).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(provision(request("tls")).secure(false)).andExpect(status().isUnauthorized());
    }

    @Test void linkNeverSignsInAndOnlySuccessfulActivationConsumesIt() throws Exception {
        String body = request("activation");
        var created = issue(body);
        String token = created.get("activationToken").asText();
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(created.has("accessUrl")).isFalse();
        var expires = java.time.Instant.parse(created.get("activationTokenExpiresAt").asText());
        assertThat(java.time.Duration.between(java.time.Instant.now(), expires).toMinutes()).isBetween(1439L, 1440L);
        assertThat(db.queryForObject("select activation_hash from company_user where user_id=?", String.class,
                created.get("userId").asLong())).matches("[a-f0-9]{64}");
        mvc.perform(get(BASE + "/me").header("X-Mock-User", "activation@partner.test")).andExpect(status().isUnauthorized());
        inspect(token, 200);
        mvc.perform(activation(token, "short")).andExpect(status().isConflict());
        inspect(token, 200);
        mvc.perform(activation(token, PASSWORD)).andExpect(status().isNoContent());
        String encoded = db.queryForObject("select password_hash from app_user where email='activation@partner.test'", String.class);
        assertThat(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().matches(PASSWORD, encoded)).isTrue();
        inspect(token, 401);
        mvc.perform(activation(token, PASSWORD)).andExpect(status().isUnauthorized());
        assertThat(issue(body).get("activationRequired").asBoolean()).isFalse();
        var statusCall = provision(body).with(r -> { r.setRequestURI(BASE + "/invitations/status"); return r; });
        var state = json.readTree(mvc.perform(statusCall).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(state.get("activationRequired").asBoolean()).isFalse();
        assertThat(state.has("activationToken")).isFalse();
        assertThat(fetch("/me/session", "activation@partner.test").get("owner").asBoolean()).isTrue();
    }

    @Test void rotationRevocationAndExpiry() throws Exception {
        String body = request("rotate");
        var first = issue(body);
        var retry = issue(body);
        assertThat(retry.has("activationToken")).isFalse();
        var replace = provision(body).header("X-Replace-Invitation", retry.get("invitationVersion").asLong());
        var next = json.readTree(mvc.perform(replace).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        inspect(first.get("activationToken").asText(), 401);
        String token = next.get("activationToken").asText();
        inspect(token, 200);
        mvc.perform(replace).andExpect(status().isConflict());
        db.update("update company_user set activation_expires_at=current_timestamp where user_id=?", next.get("userId").asLong());
        inspect(token, 401);
        var revoke = provision(body).header("X-Replace-Invitation", next.get("invitationVersion").asLong());
        mvc.perform(revoke.with(r -> { r.setRequestURI(BASE + "/invitations/revoke"); return r; }))
                .andExpect(status().isNoContent());
    }

    @Test void suspendedCompanyAndDisabledOwnerCannotActivate() throws Exception {
        var issued = issue(request("suspension"));
        var token = issued.get("activationToken").asText();
        db.update("update company set status='SUSPENDED' where id=?", issued.get("companyId").asLong());
        inspect(token, 401);
        db.update("update company set status='ACTIVE' where id=?", issued.get("companyId").asLong());
        db.update("update app_user set status='INACTIVE' where id=?", issued.get("userId").asLong());
        mvc.perform(activation(token, PASSWORD)).andExpect(status().isUnauthorized());
    }

    @Test void revokedLinkIsRejectedImmediately() throws Exception {
        String body = request("revoke");
        var issued = issue(body);
        var revoke = provision(body).header("X-Replace-Invitation", issued.get("invitationVersion").asLong());
        mvc.perform(revoke.with(r -> { r.setRequestURI(BASE + "/invitations/revoke"); return r; }))
                .andExpect(status().isNoContent());
        inspect(issued.get("activationToken").asText(), 401);
    }

    @Test void existingEmailNeverBindsAnotherCompanyAndRollsBackBranch() throws Exception {
        String body = request("originalowner");
        var first = issue(body);
        int branches = db.queryForObject("select count(*) from branch", Integer.class);
        String other = request("othercompany").replace("\"ownerEmail\":\"othercompany@",
                "\"ownerEmail\":\"originalowner@");
        mvc.perform(provision(other)).andExpect(status().isConflict());
        assertThat(db.queryForObject("select count(*) from company where email='othercompany@partner.test'", Integer.class)).isZero();
        assertThat(db.queryForObject("select count(*) from branch", Integer.class)).isEqualTo(branches);
        assertThat(db.queryForObject("select count(*) from company_user where user_id=?", Integer.class,
                first.get("userId").asLong())).isOne();
        assertThat(db.queryForObject("select count(*) from customer where user_id=?", Integer.class,
                first.get("userId").asLong())).isZero();
        inspect(first.get("activationToken").asText(), 200);
    }

    @Test void concurrentProvisionAndConsumption() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<JsonNode> register = () -> issue(request("race"));
            var results = pool.invokeAll(List.of(register, register));
            var a = results.get(0).get();
            var b = results.get(1).get();
            assertThat(a.get("companyId")).isEqualTo(b.get("companyId"));
            assertThat(a.has("activationToken")).isNotEqualTo(b.has("activationToken"));
            String token = (a.has("activationToken") ? a : b).get("activationToken").asText();
            Callable<Integer> submit = () -> mvc.perform(activation(token, PASSWORD)).andReturn().getResponse().getStatus();
            var statuses = pool.invokeAll(List.of(submit, submit));
            assertThat(List.of(statuses.get(0).get(), statuses.get(1).get())).containsOnlyOnce(204).containsAnyOf(401,409);
        } finally {
            pool.shutdownNow();
        }
    }
}
