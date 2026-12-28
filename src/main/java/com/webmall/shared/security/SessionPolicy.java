package com.webmall.shared.security;

import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.time.Instant;

@Component
public class SessionPolicy {
    @Value("${WEBMALL_CUSTOMER_IDLE:2h}") private Duration customer;
    @Value("${WEBMALL_MERCHANT_IDLE:1h}") private Duration merchant;
    @Value("${WEBMALL_POS_IDLE:30m}") private Duration pos;
    @Value("${WEBMALL_PLATFORM_IDLE:15m}") private Duration platform;
    @Value("${WEBMALL_CUSTOMER_MAX:24h}") private Duration customerMax;
    @Value("${WEBMALL_MERCHANT_MAX:12h}") private Duration merchantMax;
    @Value("${WEBMALL_PLATFORM_MAX:8h}") private Duration platformMax;

    public record Window(long remaining, boolean absolute) {}

    public Instant start(HttpSession session, String role) {
        Duration max = switch(role) {
            case "customer" -> customerMax;
            case "merchant" -> merchantMax;
            case "platform" -> platformMax;
            default -> throw new IllegalArgumentException();
        };
        Instant end = Instant.now().plus(max);
        session.setAttribute("absoluteEnd", end);
        touch(session, role);
        return end;
    }

    // Polling and ordinary session reads cannot extend this deadline.
    public static void check(HttpSession session) {
        Instant now = Instant.now();
        if (session == null || !(session.getAttribute("idleEnd") instanceof Instant idle)
                || !(session.getAttribute("absoluteEnd") instanceof Instant end)
                || !now.isBefore(idle) || !now.isBefore(end)) throw new UnauthenticatedException();
    }

    public Window activity(HttpSession session, String role) {
        check(session);
        return touch(session, role);
    }

    private Window touch(HttpSession session, String role) {
        int seconds = Math.toIntExact((switch(role) {
            case "customer" -> customer;
            case "merchant" -> merchant;
            case "pos" -> pos;
            case "platform" -> platform;
            default -> throw new IllegalArgumentException();
        }).toSeconds());
        if (seconds <= 0) throw new IllegalArgumentException("Invalid idle timeout");
        Instant now = Instant.now();
        Instant idle = now.plusSeconds(seconds);
        Instant end = (Instant) session.getAttribute("absoluteEnd");
        session.setMaxInactiveInterval(seconds);
        session.setAttribute("idleEnd", idle);
        boolean absolute = !end.isAfter(idle);
        return new Window(Duration.between(now, absolute ? end : idle).toMillis(), absolute);
    }
}
