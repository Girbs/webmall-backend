package com.webmall.identity.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RecoveryMailTests {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(RecoveryMail.class)
            .withBean(ObjectMapper.class, () -> new ObjectMapper())
            .withPropertyValues("WEBMALL_PORTAL_ORIGIN=https://merchant.example.org",
                    "WEBMALL_RECOVERY_FROM=security@example.org", "WEBMALL_RESEND_API_KEY=test-key");

    @Test void resendDoesNotLoadAws() {
        context.withPropertyValues("webmall.mail.provider=resend", "AWS_REGION=us-east-1").run(c -> {
            assertThat(c).doesNotHaveBean(SesV2Client.class);
            assertThat(c.getBean(RecoveryMail.class).enabled()).isTrue();
        });
    }

    @Test void missingRegionDoesNotFallBackToResend() {
        context.withPropertyValues("webmall.mail.provider=ses", "AWS_REGION=").run(c ->
                assertThat(c.getBean(RecoveryMail.class).enabled()).isFalse());
    }

    @Test void customerEmailsUseOnlyTheMarketplaceOrigin() {
        var ses = mock(SesV2Client.class);
        var mail = new RecoveryMail(new ObjectMapper(), Optional.of(ses), "ses",
                "https://merchant.example.org", "", "security@example.org");
        mail.marketplaceOrigin("https://shop.example.org/");
        mail.customerLink("customer@example.org", "verification", true);
        mail.customerLink("customer@example.org", "recovery", false);
        mail.customerNotice("customer@example.org", true);
        mail.customerNotice("customer@example.org", false);
        var messages = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(ses, times(4)).sendEmail(messages.capture());
        var bodies = messages.getAllValues().stream().map(m -> m.content().simple().body().text().data()).toList();
        assertThat(bodies.get(0)).contains("https://shop.example.org/verify-email#verification");
        assertThat(bodies.get(1)).contains("https://shop.example.org/reset-password#recovery");
        assertThat(bodies.get(2)).contains("https://shop.example.org/sign-in");
        assertThat(bodies.get(3)).doesNotContain("verification", "recovery");
    }

    @Test void sesUsesConfiguredSenderAndSameResetLink() {
        var ses = mock(SesV2Client.class);
        var mail = new RecoveryMail(new ObjectMapper(), Optional.of(ses), "ses",
                "https://merchant.example.org/", "", "security@example.org");
        mail.invitation("merchant@example.org", "example-token");
        mail.confirmation("merchant@example.org");
        var messages = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(ses, times(2)).sendEmail(messages.capture());
        var reset = messages.getAllValues().get(0);
        assertThat(reset.fromEmailAddress()).isEqualTo("security@example.org");
        assertThat(reset.destination().toAddresses()).containsExactly("merchant@example.org");
        assertThat(reset.content().simple().body().text().data()).contains("https://merchant.example.org/reset-password#example-token");
        assertThat(messages.getValue().content().simple().body().text().data()).doesNotContain("example-token");
    }
}
