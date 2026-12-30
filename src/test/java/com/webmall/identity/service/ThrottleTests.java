package com.webmall.identity.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The in-memory limiter behind shopper access and password recovery (audit F-06). A caller who can invent request
 * sources, or who posts many different email addresses, used to fill the table and make every later call fail with 429
 * until the window rolled over.
 */
class ThrottleTests {
    private PasswordRecovery limiter() {
        return new PasswordRecovery(null, null, null, null, null, null, null, null, null, "");
    }

    private static void refuses(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    @Test
    void aFloodOfDistinctSourcesDoesNotLockOutAnyoneElse() {
        var limiter = limiter();
        for (int i = 0; i < 6000; i++) limiter.throttleCustomer("source:flood-" + i, 100);
        assertThatCode(() -> limiter.throttleCustomer("source:honest-shopper", 100)).doesNotThrowAnyException();
        assertThatCode(() -> limiter.throttleCustomer("mail:new@example.test", 5)).doesNotThrowAnyException();
    }

    @Test
    void aKeyThatKeepsGoingIsStillRefusedWhileOthersAreServed() {
        var limiter = limiter();
        for (int i = 0; i < 5; i++) limiter.throttleCustomer("mail:busy@example.test", 5);
        refuses(() -> limiter.throttleCustomer("mail:busy@example.test", 5));
        assertThatCode(() -> limiter.throttleCustomer("mail:calm@example.test", 5)).doesNotThrowAnyException();
        refuses(() -> limiter.throttleCustomer("mail:busy@example.test", 5));
    }

    @Test
    void aKeyAtItsLimitIsNotForgottenWhenAFloodFillsTheTable() {
        var limiter = limiter();
        for (int i = 0; i < 5; i++) limiter.throttleCustomer("mail:busy@example.test", 5);
        for (int i = 0; i < 6000; i++) limiter.throttleCustomer("source:flood-" + i, 100);
        refuses(() -> limiter.throttleCustomer("mail:busy@example.test", 5));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theTableStaysBounded() throws Exception {
        var limiter = limiter();
        for (int i = 0; i < 6000; i++) limiter.throttleCustomer("source:flood-" + i, 100);
        Field table = PasswordRecovery.class.getDeclaredField("shopperAttempts");
        table.setAccessible(true);
        assertThat(((Map<String, Integer>) table.get(limiter)).size()).isLessThanOrEqualTo(5000);
    }

    @Test
    void manyDifferentEmailsDoNotLockOutPasswordRecoveryForEveryone() throws Exception {
        var limiter = limiter();
        var throttle = PasswordRecovery.class.getDeclaredMethod("throttle", String.class);
        throttle.setAccessible(true);
        for (int i = 0; i < 700; i++) throttle.invoke(limiter, "person" + i + "@example.test");
        assertThatCode(() -> {
            try {
                throttle.invoke(limiter, "real.person@example.test");
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }).doesNotThrowAnyException();
    }
}
