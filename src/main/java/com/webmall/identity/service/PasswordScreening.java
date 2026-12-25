package com.webmall.identity.service;

import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Component
public class PasswordScreening {
    private static final Pattern ENTRY = Pattern.compile("[A-F0-9]{35}:[0-9]+");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    // Pwned Passwords range protocol. Only a five-character prefix leaves the service.
    public void verify(String password) {
        try {
            String digest = HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-1")
                    .digest(password.getBytes(StandardCharsets.UTF_8)));
            var request = HttpRequest.newBuilder(URI.create("https://api.pwnedpasswords.com/range/" + digest.substring(0, 5)))
                    .timeout(Duration.ofSeconds(6)).header("Add-Padding", "true").build();
            var reply = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (reply.statusCode() == 200) {
                checkRange(digest.substring(5), reply.body());
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | NoSuchAlgorithmException ignored) {
            // Fail closed without logging passwords or hash prefixes.
        }
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    }

    static void checkRange(String suffix, String response) throws IOException {
        boolean valid = false;
        for (String row : response.lines().toList()) {
            if (!ENTRY.matcher(row).matches()) throw new IOException();
            if (row.endsWith(":0")) continue;
            valid = true;
            if (row.startsWith(suffix)) throw new BusinessRuleException("Choose a different password");
        }
        if (!valid) throw new IOException();
    }
}
