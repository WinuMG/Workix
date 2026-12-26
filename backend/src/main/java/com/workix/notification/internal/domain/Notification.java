package com.workix.notification.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One in-app notification for one person (US-11.1). The text is kept as it was when the event happened; only
 * {@code readAt} changes afterwards.
 */
@Entity
@Table(name = "notification")
public class Notification extends OrganizationOwnedEntity {

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40, updatable = false)
    private NotificationType type;

    @Column(name = "critical", nullable = false, updatable = false)
    private boolean critical;

    @Column(name = "title", nullable = false, length = 300, updatable = false)
    private String title;

    @Column(name = "message", nullable = false, length = 600, updatable = false)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 20, updatable = false)
    private NotificationTarget targetType;

    @Column(name = "target_id", nullable = false, updatable = false)
    private UUID targetId;

    @Column(name = "source_event_id", nullable = false, updatable = false)
    private UUID sourceEventId;

    @Column(name = "read_at")
    private Instant readAt;

    protected Notification() {
    }

    public Notification(UUID recipientId, NotificationContent content) {
        this.recipientId = Objects.requireNonNull(recipientId, "recipientId");
        this.type = content.type();
        this.critical = content.critical();
        this.title = content.title();
        this.message = content.message();
        this.targetType = content.targetType();
        this.targetId = content.targetId();
        this.sourceEventId = content.sourceEventId();
    }

    /** Marks it as read; the first time counts. */
    public void markRead(Instant at) {
        if (readAt == null) {
            readAt = Objects.requireNonNull(at, "at");
        }
    }

    public UUID getRecipientId() {
        return recipientId;
    }

    public NotificationType getType() {
        return type;
    }

    public boolean isCritical() {
        return critical;
    }

    public String getTitle() {
        return title;
    }

    public String getMessage() {
        return message;
    }

    public NotificationTarget getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public UUID getSourceEventId() {
        return sourceEventId;
    }

    public Instant getReadAt() {
        return readAt;
    }
}
