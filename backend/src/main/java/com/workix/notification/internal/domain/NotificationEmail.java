package com.workix.notification.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One email to one person, waiting to be sent or sent (US-11.2, sub-task 11.2.1). A failed attempt is repeated after
 * longer and longer waits; after the last one the email is given up.
 */
@Entity
@Table(name = "notification_email")
public class NotificationEmail extends OrganizationOwnedEntity {

    private static final int SUBJECT_LENGTH = 300;
    private static final int ERROR_LENGTH = 500;

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40, updatable = false)
    private NotificationType type;

    @Column(name = "source_event_id", nullable = false, updatable = false)
    private UUID sourceEventId;

    @Column(name = "subject", nullable = false, length = SUBJECT_LENGTH, updatable = false)
    private String subject;

    @Column(name = "text_body", nullable = false, updatable = false)
    private String textBody;

    @Column(name = "html_body", nullable = false, updatable = false)
    private String htmlBody;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private EmailStatus status = EmailStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    protected NotificationEmail() {
    }

    /** @param subject on one line: a line break in it would end the header of the email */
    public NotificationEmail(UUID recipientId, NotificationType type, UUID sourceEventId, String subject,
            String textBody, String htmlBody, Instant now) {
        this.recipientId = Objects.requireNonNull(recipientId, "recipientId");
        this.type = Objects.requireNonNull(type, "type");
        this.sourceEventId = Objects.requireNonNull(sourceEventId, "sourceEventId");
        this.subject = limit(subject.replaceAll("\\p{Cntrl}+", " ").strip(), SUBJECT_LENGTH);
        this.textBody = Objects.requireNonNull(textBody, "textBody");
        this.htmlBody = Objects.requireNonNull(htmlBody, "htmlBody");
        this.nextAttemptAt = Objects.requireNonNull(now, "now");
    }

    public boolean isDue(Instant now) {
        return status == EmailStatus.PENDING && !nextAttemptAt.isAfter(now);
    }

    public void sent(Instant now) {
        attempts++;
        sentAt = now;
        finish(EmailStatus.SENT, null);
    }

    /** The recipient can no longer log in, so what the email says is no longer for them. */
    public void skip() {
        finish(EmailStatus.SKIPPED, null);
    }

    /**
     * An attempt failed.
     *
     * @param waits how long to wait before each retry, so their number is the number of retries
     * @return whether it is tried again
     */
    public boolean failed(String error, Instant now, List<Duration> waits) {
        attempts++;
        if (attempts > waits.size()) {
            finish(EmailStatus.FAILED, limit(error, ERROR_LENGTH));
            return false;
        }
        lastError = limit(error, ERROR_LENGTH);
        nextAttemptAt = now.plus(waits.get(attempts - 1));
        return true;
    }

    private void finish(EmailStatus end, String error) {
        status = end;
        nextAttemptAt = null;
        lastError = error;
    }

    private static String limit(String text, int length) {
        return text == null || text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }

    public UUID getRecipientId() {
        return recipientId;
    }

    public NotificationType getType() {
        return type;
    }

    public String getSubject() {
        return subject;
    }

    public String getTextBody() {
        return textBody;
    }

    public String getHtmlBody() {
        return htmlBody;
    }

    public EmailStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getLastError() {
        return lastError;
    }
}
