package com.webmall.portal;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.webmall.identity.service.CustomerAccess;
import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A resend always answers 202 so nobody can learn which addresses have accounts, and the mail is built on a background
 * queue. When nothing is sent, the server log now says why (without the address), so support can tell an already
 * verified account from an unknown address from a mail provider failure. Runs on H2, or on PostgreSQL when
 * SPRING_DATASOURCE_URL is set.
 */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:resendoutcome;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class ResendOutcomeTests extends PortalApiTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers";
    private static final String PASSWORD = "green bicycle sunrise";
    @MockBean RecoveryMail mail;

    private final Logger logger = (Logger) LoggerFactory.getLogger(CustomerAccess.class);
    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
        @Override protected void append(ILoggingEvent event) { messages.add(event.getFormattedMessage()); }
    };

    @BeforeEach
    void capture() {
        appender.start();
        logger.addAppender(appender);
        when(mail.customerEnabled()).thenReturn(true);
    }

    @AfterEach
    void release() {
        logger.detachAppender(appender);
    }

    private void call(String action, String payload, int code) throws Exception {
        mvc.perform(post(AUTH + "/" + action).secure(true).contentType("application/json").content(payload))
                .andExpect(status().is(code));
    }

    private void awaitLog(String text) {
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(messages).anyMatch(m -> m.contains(text)));
    }

    @Test
    void aResendForAnAlreadyVerifiedAccountSaysSoInTheLog() throws Exception {
        String email = CustomerApiTests.uniqueEmail();
        call("register", "{\"email\":\"" + email + "\",\"firstName\":\"Sam\",\"lastName\":\"Lee\",\"acceptTerms\":true,"
                + "\"password\":\"" + PASSWORD + "\"}", 202);
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(5000)).customerLink(eq(email), token.capture(), eq(true));
        call("verify", "{\"token\":\"" + token.getValue() + "\",\"password\":\"" + PASSWORD + "\"}", 200);

        call("resend", "{\"email\":\"" + email + "\"}", 202);

        awaitLog("Verification email not sent: the account is already verified");
        assertThat(messages).noneMatch(m -> m.contains(email));
        verify(mail).customerLink(eq(email), anyString(), eq(true));
    }

    @Test
    void anUnknownAddressSaysSoInTheLogForBothKindsOfLink() throws Exception {
        String email = CustomerApiTests.uniqueEmail();

        call("resend", "{\"email\":\"" + email + "\"}", 202);
        call("forgot-password", "{\"email\":\"" + email + "\"}", 202);

        awaitLog("Verification email not sent: no customer account for this address");
        awaitLog("Password reset email not sent: no customer account for this address");
        assertThat(messages).noneMatch(m -> m.contains(email));
        verify(mail, never()).customerLink(eq(email), anyString(), anyBoolean());
    }

    @Test
    void aResendThatIsSentLogsNoSkipReason() throws Exception {
        String email = CustomerApiTests.uniqueEmail();
        call("register", "{\"email\":\"" + email + "\",\"firstName\":\"Sam\",\"lastName\":\"Lee\",\"acceptTerms\":true,"
                + "\"password\":\"" + PASSWORD + "\"}", 202);
        verify(mail, timeout(5000)).customerLink(eq(email), anyString(), eq(true));

        call("resend", "{\"email\":\"" + email + "\"}", 202);

        verify(mail, timeout(5000).times(2)).customerLink(eq(email), anyString(), eq(true));
        assertThat(messages).noneMatch(m -> m.contains("email not sent"));
    }
}
