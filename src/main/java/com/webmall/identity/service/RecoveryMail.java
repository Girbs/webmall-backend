package com.webmall.identity.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import java.util.Optional;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class RecoveryMail implements com.webmall.identity.api.SellerMail {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RecoveryMail.class);
    private static final String RESEND_ENDPOINT = "https://api.resend.com/emails";

    private final HttpClient client;
    private final Optional<SesV2Client> ses;
    private final String provider;

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "webmall.mail.provider", havingValue = "ses")
    static SesV2Client recoverySes(@Value("${AWS_REGION:}") String region) {
        if (region.isBlank()) return null;
        return SesV2Client.builder().region(Region.of(region))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(10))
                        .apiCallAttemptTimeout(Duration.ofSeconds(5))).build();
    }

    private final ObjectMapper json;
    private final String origin;
    private final String key;
    private final String from;

    public RecoveryMail(ObjectMapper json, Optional<SesV2Client> ses, @Value("${webmall.mail.provider}") String provider,
                         @Value("${WEBMALL_PORTAL_ORIGIN:}") String origin,
                        @Value("${WEBMALL_RESEND_API_KEY:}") String key,
                        @Value("${WEBMALL_RECOVERY_FROM:}") String from) {
        this.provider = provider;
        this.ses = ses;
        this.client = "resend".equals(provider)
                ? HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build() : null;
        this.json = json;
        this.origin = origin.replaceFirst("/$", "");
        this.key = key;
        this.from = from;
    }

    private String marketplace = "";
    private String endpoint = RESEND_ENDPOINT;

    /** Lets a test point the Resend client at a local stand-in; production always uses the Resend API. */
    void resendEndpoint(String value) { endpoint = value; }

    @Value("${WEBMALL_MARKETPLACE_ORIGIN:}")
    void marketplaceOrigin(String value) { marketplace = value.trim().replaceFirst("/$", ""); }

    public boolean enabled() { return enabled(origin); }

    public boolean customerEnabled() { return enabled(marketplace); }

    private boolean enabled(String origin) {
        boolean configured = switch (provider) {
            case "ses" -> ses.isPresent();
            case "resend" -> !key.isBlank();
            default -> false;
        };
        return configured && !from.isBlank() && origin.matches("https://[a-zA-Z0-9.-]+")
                && !origin.toLowerCase(java.util.Locale.ROOT).endsWith(".railway.internal");
    }

    public void platformInvitation(String email, String token) {
        if (!enabled()) throw new IllegalStateException("Recovery email unavailable");
        send(email, "Reset your Webmall platform owner password",
                "Use this single-use link within 30 minutes to choose a new platform password:\n\n"
                + origin + "/platform/reset-password#" + token
                + "\n\nIf you did not request this, ignore the email. Your password has not changed.");
    }

    public void platformConfirmation(String email) {
        if (!enabled()) throw new IllegalStateException("Recovery email unavailable");
        send(email, "Webmall platform owner password changed",
                "Your platform password changed and previous sessions ended. If this was unexpected, contact Webmall support immediately.");
    }

    public void invitation(String email, String token) {
        if (!enabled()) throw new IllegalStateException("Recovery email unavailable");
        send(email, "Reset your Webmall merchant password",
                "Use this link within 30 minutes to choose a new password:\n\n" + origin + "/reset-password#" + token
                + "\n\nIf you did not request a password reset, ignore this message. Your password has not changed.");
    }

    public void confirmation(String email) {
        if (!enabled()) throw new IllegalStateException("Recovery email unavailable");
        send(email, "Your Webmall merchant password changed",
                "Your password was changed and previous sessions ended. If this was not you, contact Webmall support immediately.");
    }

    public void purchaseLink(String email, String tracking, String activation) {
        if (!customerEnabled()) throw new IllegalStateException("Customer email unavailable");
        String text = tracking == null ? "" : "Your order was placed. View your order and track progress for 30 days:\n"
                + marketplace + "/purchase#track=" + tracking + "\n\n";
        if (activation != null) text += "Create your Webmall account within 24 hours:\n"
                + marketplace + "/purchase#activate=" + activation + "\n";
        send(email, tracking == null ? "Activate your Webmall account" : "Webmall order confirmation", text);
    }

    public void customerLink(String email, String token, boolean verification) {
        if (!customerEnabled()) throw new IllegalStateException("Customer email unavailable");
        String action = verification ? "Verify your email" : "Reset your password";
        String path = verification ? "/verify-email#" : "/reset-password#";
        send(email, "Webmall | " + action, action + " within " + (verification ? "24 hours" : "30 minutes")
                + " using this link:\n\n" + marketplace + path + token
                + "\n\nIf you did not request this, ignore this email.\nWebmall Marketplace");
    }

    public void orderActivity(String email,String reference,String event,long orderId,long activityId,boolean seller) {
        if (!(seller?enabled():customerEnabled()) || email==null || email.isBlank())
            throw new IllegalStateException("Order mail unavailable");
        String url=seller ? origin+"/sales?order="+orderId : marketplace+"/account/orders/"+orderId;
        if (seller && "CUSTOMER_MESSAGE".equals(event)) url += "&tab=messages";
        String change=switch(event) {
            case "PLACED" -> "Order placed. Awaiting seller confirmation. No online payment was taken.";
            case "RESERVATION_ENDING" -> "Your reservation is approaching its deadline.";
            case "READY" -> "Your order is ready. Check the fulfillment details.";
            case "CUSTOMER_MESSAGE","SELLER_MESSAGE" -> "You have a new order message.";
            default -> event.replace('_',' ').toLowerCase(java.util.Locale.ROOT);
        };
        send(email,"WebMall order "+reference+" · "+change,
                "Order "+reference+"\n"+change+"\n\nSign in to view this order:\n"+url,
                "order-update-"+activityId+"-"+seller);
    }

    public void communityInvitation(String email, String sender) {
        if (!customerEnabled()) throw new IllegalStateException("Community mail unavailable");
        send(email, "Invitation to connect on WebMall",
                "@" + sender + " invited you to connect on WebMall Community.\n\n"
                + "Open your invitation within seven days:\n" + marketplace + "/community?view=requests"
                + "\n\nSign in or create an account using this email address. Verify your email and choose a Community profile if prompted. "
                + "Select Accept to connect. If you don't know this person, you can ignore the invitation.");
    }

    public void communityNotice(String email) {
        if (customerEnabled()) send(email, "New activity in WebMall Community",
                "Sign in to review your notifications at " + marketplace + "/community?view=notifications"
                        + "\nYou can turn off these emails in Community notifications.");
    }

    public void customerNotice(String email, boolean welcome) {
        if (!customerEnabled()) throw new IllegalStateException("Customer email unavailable");
        send(email, welcome ? "Welcome to Webmall" : "Your Webmall password changed",
                welcome ? "Your email is verified. Sign in to Webmall Marketplace at " + marketplace + "/sign-in"
                        : "Your Webmall password changed and previous sessions ended. Contact Webmall support if this was unexpected.");
    }

    @Override
    public void orderPlaced(String recipient, String reference, String amount, long orderId) {
        if (!enabled() || recipient == null || recipient.isBlank())
            throw new IllegalStateException("Seller notifications unavailable");
        send(recipient, "New Webmall order " + reference,
                "A customer placed order " + reference + ".\nOrder total: " + amount
                + "\n\nOpen Orders in the Merchant Portal to review the items, payment status and delivery details."
                + "\n" + origin + "/sales?order=" + orderId + "\n\nThis notification does not confirm payment.", "seller-order-" + orderId);
    }

    public void propertyRecommendation(String email, String agency, String broker, String note, List<String> titles,
                                       String token, boolean newcomer, long recommendation) {
        if (!customerEnabled()) throw new IllegalStateException("Customer email unavailable");
        var text = new StringBuilder(agency + " (" + broker + ") recommended properties for you on Webmall.\n\n");
        if (note != null && !note.isBlank()) text.append("Message from the broker:\n").append(note).append("\n\n");
        titles.stream().limit(10).forEach(title -> text.append("• ").append(title).append('\n'));
        text.append(newcomer
                ? "\nCreate your Webmall account with this email address to view them. The link works once and expires in 7 days:\n"
                    + marketplace + "/real-estate/invitation#" + token
                : "\nSign in to view your recommended properties:\n" + marketplace + "/account/properties?tab=recommended");
        text.append("\n\nWebmall does not act as a real estate broker. You can stop these emails in your account preferences.");
        send(email, "Properties recommended by " + agency, text.toString(), "property-recommendation-" + recommendation);
    }

    public void propertyInquiry(String email, String title, long inquiryId) {
        if (!enabled() || email == null || email.isBlank()) throw new IllegalStateException("Seller notifications unavailable");
        send(email, "New property inquiry · " + title,
                "A customer asked about \"" + title + "\".\n\nOpen Inquiries in the Merchant Portal to reply:\n"
                + origin + "/real-estate/inquiries?inquiry=" + inquiryId, "property-inquiry-" + inquiryId);
    }

    private void send(String email, String subject, String text) {
        send(email, subject, text, null);
    }

    private void send(String email, String subject, String text, String keyId) {
        if ("ses".equals(provider)) {
            var message = SendEmailRequest.builder().fromEmailAddress(from)
                    .destination(d -> d.toAddresses(email))
                    .content(c -> c.simple(m -> m.subject(s -> s.data(subject).charset("UTF-8"))
                            .body(b -> b.text(t -> t.data(text).charset("UTF-8")))))
                    .build();
            try {
                ses.orElseThrow().sendEmail(message);
                return;
            } catch (SdkException failure) {
                refused("ses", failure instanceof AwsServiceException service ? service.statusCode() : 0,
                        failure instanceof AwsServiceException service && service.awsErrorDetails() != null
                                ? service.awsErrorDetails().errorCode() : null, failure);
            }
        } else {
            sendWithResend(email, subject, text, keyId);
        }
    }

    private void sendWithResend(String email, String subject, String text, String keyId) {
        int status = 0;
        String reason = null;
        Exception failure = null;
        try {
            var body = json.writeValueAsBytes(Map.of("from", from, "to", List.of(email), "subject", subject, "text", text));
            var builder = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json");
            if (keyId != null) builder.header("Idempotency-Key", keyId);
            var request = builder.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            status = response.statusCode();
            if (status / 100 == 2) return;
            reason = resendReason(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failure = e;
        } catch (IOException e) {
            failure = e;
        }
        refused("resend", status, reason, failure);
    }

    /** Resend names its refusals (validation_error, invalid_api_key ...); a name is safe to log, free text is not. */
    private String resendReason(byte[] body) {
        try {
            if (body.length > 4096) return null;
            return safeName(json.readTree(body).path("name").asText(null));
        } catch (IOException | RuntimeException notJson) {
            return null;
        }
    }

    /** A provider's error code is logged only when it is a plain identifier, never when it could hold an address or link. */
    private static String safeName(String name) {
        return name != null && name.matches("[A-Za-z0-9_.-]{1,64}") ? name : null;
    }

    /**
     * Records why a provider refused or never answered, so a rejected sender, a bad key and an SES sandbox can be told
     * apart in the log. Only the provider, HTTP status, error code and exception types are written: never the recipient,
     * the link, or the provider's message text, and the provider's exception is not attached as a cause.
     */
    private void refused(String via, int status, String reason, Exception failure) {
        String type = failure == null ? "" : " failure=" + failure.getClass().getSimpleName();
        Throwable root = failure;
        while (root != null && root.getCause() != null && root.getCause() != root) root = root.getCause();
        String cause = root == null || root == failure ? "" : " cause=" + root.getClass().getSimpleName();
        log.error("Email delivery failed provider={} status={} reason={}{}{}", via, status == 0 ? "none" : status,
                safeName(reason) == null ? "none" : reason, type, cause);
        throw new IllegalStateException("Recovery email unavailable");
    }
}
