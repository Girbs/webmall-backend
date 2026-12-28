package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties={"spring.autoconfigure.exclude=", "webmall.orders.mail-start-ms=3600000"})
class JdbcSessionTests extends OrderTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers/";
    @MockBean RecoveryMail mail;

    @org.springframework.beans.factory.annotation.Autowired
    com.webmall.shared.security.SessionPolicy policy;

    @Test
    void activityCannotReviveExpiredSessionsOrExtendAbsoluteLimit() {
        var session = new org.springframework.mock.web.MockHttpSession();
        var end = policy.start(session, "merchant");
        assertThat(session.getMaxInactiveInterval()).isEqualTo(3600);
        policy.activity(session, "pos");
        assertThat(session.getMaxInactiveInterval()).isEqualTo(1800);
        assertThat(session.getAttribute("absoluteEnd")).isEqualTo(end);
        session.setAttribute("idleEnd", java.time.Instant.EPOCH);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> policy.activity(session, "merchant"))
                .isInstanceOf(com.webmall.shared.security.UnauthenticatedException.class);
        policy.start(session, "platform");
        assertThat(session.getMaxInactiveInterval()).isEqualTo(900);
        session.setAttribute("absoluteEnd", java.time.Instant.EPOCH);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> policy.activity(session, "platform"))
                .isInstanceOf(com.webmall.shared.security.UnauthenticatedException.class);
    }

    @Test
    void jdbcLoginRotationAndLogout() throws Exception {
        when(mail.customerEnabled()).thenReturn(true);
        String email = CustomerApiTests.uniqueEmail();
        String account = "{\"email\":\"" + email + "\",\"password\":\"green bicycle sunrise\",";
        mvc.perform(post(AUTH+"register").secure(true).contentType("application/json").content(account+
                "\"firstName\":\"Sam\",\"lastName\":\"Lee\",\"acceptTerms\":true}")).andExpect(status().isAccepted());
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail,timeout(5000)).customerLink(eq(email),token.capture(),eq(true));
        mvc.perform(post(AUTH+"verify").secure(true).contentType("application/json")
                .content("{\"token\":\""+token.getValue()+"\",\"password\":\"green bicycle sunrise\"}")).andExpect(status().isOk());
        var login = mvc.perform(post(AUTH+"login").secure(true).contentType("application/json")
                .content(account+"\"remember\":true}")).andExpect(status().isOk()).andReturn().getResponse();
        var session = login.getCookie("__Host-WebmallPlatform");
        var device = login.getCookie("__Host-WebmallDevice");
        assertThat(session).isNotNull();
        assertThat(device.isHttpOnly() && device.getSecure()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from spring_session",Integer.class)).isPositive();
        mvc.perform(post(AUTH+"me/activity").secure(true).cookie(session).contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(org.hamcrest.Matchers.greaterThan(7100000)));
        var restored = mvc.perform(post(AUTH+"resume").secure(true).cookie(device).contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andReturn().getResponse();
        var next = restored.getCookie("__Host-WebmallDevice");
        assertThat(next.getValue()).isNotEqualTo(device.getValue());
        mvc.perform(post(AUTH+"resume").secure(true).cookie(device).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        var current = restored.getCookie("__Host-WebmallPlatform");
        mvc.perform(post(AUTH+"logout").secure(true).cookie(current,next).contentType("application/json").content("{}"))
                .andExpect(status().isOk());
        mvc.perform(post(AUTH+"resume").secure(true).cookie(next).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
