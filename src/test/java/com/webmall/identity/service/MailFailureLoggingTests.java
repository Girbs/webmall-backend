package com.webmall.identity.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An email that cannot be sent used to leave only "Account email request failed" in the log: the provider's status and
 * error were thrown away, so a rejected sender, a wrong API key and an SES sandbox all looked the same. The log now
 * says which provider failed and why, and never the recipient, the link, the token or the provider's message text.
 */
class MailFailureLoggingTests {
    private static final String RECIPIENT = "customer@example.org";
    private static final String TOKEN = "secret-link-token";

    private final Logger logger = (Logger) LoggerFactory.getLogger(RecoveryMail.class);
    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private HttpServer provider;

    @BeforeEach
    void capture() {
        captured.start();
        logger.addAppender(captured);
    }

    @AfterEach
    void release() {
        logger.detachAppender(captured);
        if (provider != null) provider.stop(0);
    }

    private String logged() {
        return captured.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
    }

    private void assertNothingPrivateWasLogged() {
        assertThat(logged()).doesNotContain(RECIPIENT).doesNotContain(TOKEN).doesNotContain("shop.example.org");
    }

    private RecoveryMail viaSes(SesV2Client client) {
        var mail = new RecoveryMail(new ObjectMapper(), Optional.of(client), "ses",
                "https://merchant.example.org", "", "security@example.org");
        mail.marketplaceOrigin("https://shop.example.org");
        return mail;
    }

    private RecoveryMail viaResend(String endpoint) {
        var mail = new RecoveryMail(new ObjectMapper(), Optional.empty(), "resend",
                "https://merchant.example.org", "test-key", "security@example.org");
        mail.marketplaceOrigin("https://shop.example.org");
        mail.resendEndpoint(endpoint);
        return mail;
    }

    /** A stand-in for the Resend API that answers every request with this status and body. */
    private String providerAnswering(int status, String body) throws IOException {
        provider = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        provider.createContext("/emails", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        provider.start();
        return "http://127.0.0.1:" + provider.getAddress().getPort() + "/emails";
    }

    private void refuses(RecoveryMail mail) {
        assertThatThrownBy(() -> mail.customerLink(RECIPIENT, TOKEN, true))
                .isInstanceOf(IllegalStateException.class).hasMessage("Recovery email unavailable");
    }

    @Test
    void sesRefusalIsLoggedWithItsStatusAndErrorCode() {
        var ses = mock(SesV2Client.class);
        when(ses.sendEmail(any(SendEmailRequest.class))).thenThrow(SesV2Exception.builder().statusCode(400)
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("MessageRejected")
                        .errorMessage("Email address is not verified: " + RECIPIENT).build())
                .message("Email address is not verified: " + RECIPIENT).build());
        refuses(viaSes(ses));
        assertThat(captured.list).hasSize(1);
        assertThat(captured.list.get(0).getLevel()).isEqualTo(Level.ERROR);
        assertThat(logged()).contains("ses").contains("400").contains("MessageRejected");
        assertNothingPrivateWasLogged();
    }

    @Test
    void sesClientFailureIsLoggedByTypeAndCause() {
        var ses = mock(SesV2Client.class);
        when(ses.sendEmail(any(SendEmailRequest.class))).thenThrow(SdkClientException.create(
                "Unable to execute HTTP request for " + RECIPIENT, new java.net.UnknownHostException(RECIPIENT)));
        refuses(viaSes(ses));
        assertThat(logged()).contains("ses").contains("SdkClientException").contains("UnknownHostException");
        assertNothingPrivateWasLogged();
    }

    @Test
    void resendRefusalIsLoggedWithItsStatusAndReasonName() throws IOException {
        refuses(viaResend(providerAnswering(403, "{\"statusCode\":403,\"name\":\"validation_error\","
                + "\"message\":\"You can only send testing emails to your own address (" + RECIPIENT + ").\"}")));
        assertThat(captured.list).hasSize(1);
        assertThat(captured.list.get(0).getLevel()).isEqualTo(Level.ERROR);
        assertThat(logged()).contains("resend").contains("403").contains("validation_error");
        assertNothingPrivateWasLogged();
    }

    @Test
    void aReasonThatIsNotAPlainNameIsLeftOut() throws IOException {
        refuses(viaResend(providerAnswering(422, "{\"name\":\"Owner is " + RECIPIENT + "\"}")));
        assertThat(logged()).contains("resend").contains("422");
        assertNothingPrivateWasLogged();
    }

    @Test
    void anAnswerThatIsNotJsonStillGivesTheStatus() throws IOException {
        refuses(viaResend(providerAnswering(502, "<html>Bad gateway for " + RECIPIENT + "</html>")));
        assertThat(logged()).contains("resend").contains("502");
        assertNothingPrivateWasLogged();
    }

    @Test
    void anUnreachableProviderIsLoggedByType() {
        refuses(viaResend("http://127.0.0.1:1/emails"));
        assertThat(logged()).contains("resend").contains("ConnectException");
        assertNothingPrivateWasLogged();
    }

    @Test
    void anAcceptedMessageLogsNothingAndDoesNotThrow() throws IOException {
        var mail = viaResend(providerAnswering(200, "{\"id\":\"abc\"}"));
        assertThatCode(() -> mail.customerLink(RECIPIENT, TOKEN, true)).doesNotThrowAnyException();
        assertThat(captured.list).isEmpty();
    }
}

