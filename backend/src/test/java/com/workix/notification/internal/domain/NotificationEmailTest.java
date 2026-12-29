package com.workix.notification.internal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationEmailTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");
    static final List<Duration> WAITS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15),
            Duration.ofHours(1), Duration.ofHours(4));

    static NotificationEmail email(String subject) {
        return new NotificationEmail(UUID.randomUUID(), NotificationType.LOW_STOCK, UUID.randomUUID(), subject, "text",
                "<p>html</p>", NOW);
    }

    /** Sub-task 11.2.1: the first attempt and five more, each after a longer wait, and then no more. */
    @Test
    void aFailingEmailIsTriedFiveMoreTimesWithLongerWaits() {
        NotificationEmail email = email("Low stock");
        Instant now = NOW;
        List<Duration> waited = new ArrayList<>();
        while (email.failed("connection refused", now, WAITS)) {
            assertThat(email.getStatus()).isEqualTo(EmailStatus.PENDING);
            assertThat(email.isDue(email.getNextAttemptAt().minusMillis(1))).isFalse();
            waited.add(Duration.between(now, email.getNextAttemptAt()));
            now = email.getNextAttemptAt();
            assertThat(email.isDue(now)).isTrue();
        }
        assertThat(waited).isEqualTo(WAITS);
        assertThat(email.getAttempts()).isEqualTo(6);
        assertThat(email.getStatus()).isEqualTo(EmailStatus.FAILED);
        assertThat(email.getNextAttemptAt()).isNull();
        assertThat(email.getLastError()).isEqualTo("connection refused");
        assertThat(email.isDue(now.plus(Duration.ofDays(1)))).isFalse();
    }

    @Test
    void aRetryThatWorksForgetsTheProblem() {
        NotificationEmail email = email("Low stock");
        email.failed("connection refused", NOW, WAITS);
        email.sent(NOW.plusSeconds(60));
        assertThat(email.getStatus()).isEqualTo(EmailStatus.SENT);
        assertThat(email.getSentAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(email.getAttempts()).isEqualTo(2);
        assertThat(email.getLastError()).isNull();
    }

    /** A name typed with a line break must not add a header to the email. */
    @Test
    void theSubjectIsOneLineOfLimitedLength() {
        assertThat(email("Low stock: seal\r\nBcc: someone@example.com").getSubject())
                .isEqualTo("Low stock: seal Bcc: someone@example.com");
        assertThat(email("x".repeat(400)).getSubject()).hasSize(300).endsWith("…");
    }

    @Test
    void aLongErrorIsCut() {
        NotificationEmail email = email("Low stock");
        email.failed("e".repeat(900), NOW, WAITS);
        assertThat(email.getLastError()).hasSize(500);
        email.failed(null, NOW, WAITS);
        assertThat(email.getLastError()).isNull();
    }
}
