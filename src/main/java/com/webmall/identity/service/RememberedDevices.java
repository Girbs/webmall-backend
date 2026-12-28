package com.webmall.identity.service;

import com.webmall.identity.domain.Customer;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.identity.security.CustomerSessions;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.WebUtils;
import java.time.Duration;

@Service
@RequiredArgsConstructor
public class RememberedDevices {
    private static final String COOKIE = "__Host-WebmallDevice";
    private final JdbcClient db;
    private final CustomerRepository customers;
    private final PasswordRecovery tokens;
    private final CustomerSessions sessions;
    @Value("${WEBMALL_REMEMBER_MAX:30d}") private Duration lifetime;

    private String hash(HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, COOKIE);
        return cookie == null ? null : AccessLinkService.hash(cookie.getValue());
    }

    private void cookie(HttpServletResponse response, String token, Duration age) {
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE, token).secure(true)
                .httpOnly(true).sameSite("Strict").path("/").maxAge(age).build().toString());
    }

    @Transactional
    public void forget(HttpServletRequest request, HttpServletResponse response) {
        String key = hash(request);
        if (key != null) {
            db.sql("delete from customer_device where token_hash=?").param(key).update();
            cookie(response, "", Duration.ZERO);
        }
    }

    @Transactional
    public void login(HttpServletRequest request, HttpServletResponse response, Customer customer, boolean remember) {
        forget(request, response);
        if (remember) {
            String token = tokens.token();
            db.sql("insert into customer_device(token_hash, customer_id, revision, expires_at) values(?,?,?,?)")
                    .params(AccessLinkService.hash(token), customer.getId(), customer.revision(),
                            System.currentTimeMillis() + lifetime.toMillis()).update();
            cookie(response, token, lifetime);
        }
    }

    private record Device(long customerId, long revision, long expiresAt) {}

    @Transactional
    public void resume(HttpServletRequest request, HttpServletResponse response) {
        String key = hash(request);
        if (key == null) throw new UnauthenticatedException();
        var device = db.sql("select customer_id,revision,expires_at from customer_device where token_hash=? for update")
                .param(key).query(Device.class).optional().orElseThrow(UnauthenticatedException::new);
        long remaining = device.expiresAt() - System.currentTimeMillis();
        if (remaining < 1000) throw new UnauthenticatedException();
        var customer = customers.findById(device.customerId()).filter(CustomerSessions::enabled)
                .filter(c -> c.revision() == device.revision()).orElseThrow(UnauthenticatedException::new);
        String next = tokens.token();
        if (db.sql("update customer_device set token_hash=? where token_hash=?")
                .params(AccessLinkService.hash(next), key).update() != 1) throw new UnauthenticatedException();
        sessions.start(request, customer);
        cookie(response, next, Duration.ofMillis(remaining));
    }

    @Scheduled(fixedDelayString="PT1H")
    public void clean() {
        db.sql("delete from customer_device where expires_at <= ?").param(System.currentTimeMillis()).update();
    }
}
