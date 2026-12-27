package com.webmall.identity.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;

/** Server-side boundary for an approved WhatsApp Business template delivery endpoint. */
@Service
public class WhatsAppInvitations {
    private final ObjectMapper json;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    @Value("${WEBMALL_WHATSAPP_ENDPOINT:}") private String endpoint;
    @Value("${WEBMALL_WHATSAPP_BEARER:}") private String bearer;
    @Value("${WEBMALL_WHATSAPP_TEMPLATE:}") private String template;
    @Value("${WEBMALL_MARKETPLACE_ORIGIN:}") private String origin;

    public WhatsAppInvitations(ObjectMapper json) { this.json=json; }

    public boolean enabled() {
        return endpoint.startsWith("https://") && !bearer.isBlank() && !template.isBlank()
                && origin.matches("https://[A-Za-z0-9.-]+/?") && !origin.contains(".railway.internal");
    }

    void send(String phone,String token) {
        if (!enabled()) throw new IllegalStateException("WhatsApp delivery is unavailable");
        try {
            var payload=Map.of("to",phone,"template",template,"url",origin.replaceFirst("/$","")+"/purchase#phone="+token);
            var request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(10))
                    .header("Authorization","Bearer "+bearer).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            int status=client.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
            if(status>=200 && status<300) return;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Transport errors can include sensitive provider information.
        }
        throw new IllegalStateException("WhatsApp invitation could not be submitted");
    }
}
