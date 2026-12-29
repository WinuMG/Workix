package com.workix.notification.internal.service;

import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.notification.internal.domain.NotificationEmail;
import com.workix.notification.internal.domain.NotificationEmailRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The steps around sending one email, each in its own short transaction: no database connection is held while the mail
 * server answers, and one email's failure does not undo another one's result.
 */
@Service
class EmailDelivery {

    private static final Logger log = LoggerFactory.getLogger(EmailDelivery.class);

    private final NotificationEmailRepository emails;
    private final UserDirectory users;
    private final EmailProperties properties;
    private final Clock clock;
    private final Counter sent;
    private final Counter retried;
    private final Counter failed;

    EmailDelivery(NotificationEmailRepository emails, UserDirectory users, EmailProperties properties, Clock clock,
            MeterRegistry metrics) {
        this.emails = emails;
        this.users = users;
        this.properties = properties;
        this.clock = clock;
        this.sent = counter(metrics, "sent");
        this.retried = counter(metrics, "retried");
        this.failed = counter(metrics, "failed");
    }

    private static Counter counter(MeterRegistry metrics, String outcome) {
        return Counter.builder("workix.emails")
                .description("Attempts to send an email; failed means given up")
                .tag("outcome", outcome)
                .register(metrics);
    }

    /** An email with the address it goes to now. */
    record Outgoing(UUID id, String to, String subject, String text, String html) {
    }

    @Transactional(readOnly = true)
    public List<UUID> due() {
        return emails.findDue(clock.instant(), Limit.of(properties.batchSize()));
    }

    /** Empty when there is nothing to send any more, for example because the recipient was deactivated. */
    @Transactional
    public Optional<Outgoing> prepare(UUID id) {
        NotificationEmail email = emails.findById(id).orElse(null);
        if (email == null || !email.isDue(clock.instant())) {
            return Optional.empty();
        }
        UserSummary recipient = users.findUsers(List.of(email.getRecipientId())).get(email.getRecipientId());
        if (recipient == null || !recipient.active()) {
            email.skip();
            return Optional.empty();
        }
        return Optional.of(new Outgoing(id, recipient.email(), email.getSubject(), email.getTextBody(),
                email.getHtmlBody()));
    }

    @Transactional
    public void sent(UUID id) {
        emails.findById(id).ifPresent(email -> email.sent(clock.instant()));
        sent.increment();
    }

    /** Plans the next attempt, or gives up after the last one. The log names no addresses, which are personal data. */
    @Transactional
    public void failed(UUID id, Exception problem) {
        emails.findById(id).ifPresent(email -> {
            if (email.failed(problem.getMessage(), clock.instant(), properties.retryWaits())) {
                retried.increment();
                log.warn("Email {} ({}) could not be sent, attempt {}; the next one is at {}. {}", id,
                        email.getType(), email.getAttempts(), email.getNextAttemptAt(), problem.getClass().getName());
            } else {
                failed.increment();
                log.error("Giving up on email {} ({}) after {} attempts; the reason is in "
                        + "notification_email.last_error.", id, email.getType(), email.getAttempts());
            }
        });
    }

    @Transactional
    public int deleteOld() {
        return emails.deleteFinishedBefore(clock.instant().minus(properties.retention()));
    }
}
