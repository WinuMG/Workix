package com.workix.identity.internal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The failed-login limit on the account itself (no database needed). */
class UserAccountTest {

    static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");
    static final Duration LOCK = Duration.ofMinutes(15);

    UserAccount user = new UserAccount(UUID.randomUUID(), "  Jane.Doe@Example.COM ", "{noop}x", "Jane Doe");

    @Test
    void storesEmailInLowerCase() {
        assertThat(user.getEmail()).isEqualTo("jane.doe@example.com");
    }

    @Test
    void locksAfterTheMaximumNumberOfFailedLogins() {
        for (int attempt = 1; attempt < 5; attempt++) {
            assertThat(user.recordFailedLogin(T0, 5, LOCK)).as("attempt %d", attempt).isFalse();
            assertThat(user.isLocked(T0)).isFalse();
        }

        assertThat(user.recordFailedLogin(T0, 5, LOCK)).isTrue();

        assertThat(user.isLocked(T0)).isTrue();
        assertThat(user.getLockedUntil()).isEqualTo(T0.plus(LOCK));
    }

    @Test
    void lockEndsAfterTheLockDuration() {
        lock();

        assertThat(user.isLocked(T0.plus(LOCK).minusSeconds(1))).isTrue();
        assertThat(user.isLocked(T0.plus(LOCK))).isFalse();
    }

    @Test
    void countingStartsAgainAfterTheLockEnds() {
        lock();
        Instant later = T0.plus(LOCK).plusSeconds(1);

        assertThat(user.recordFailedLogin(later, 5, LOCK)).isFalse();

        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
        assertThat(user.isLocked(later)).isFalse();
    }

    @Test
    void successfulLoginResetsTheCounter() {
        user.recordFailedLogin(T0, 5, LOCK);
        user.recordFailedLogin(T0, 5, LOCK);

        user.recordSuccessfulLogin(T0);

        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getLastLoginAt()).isEqualTo(T0);
    }

    private void lock() {
        for (int i = 0; i < 5; i++) {
            user.recordFailedLogin(T0, 5, LOCK);
        }
    }
}
