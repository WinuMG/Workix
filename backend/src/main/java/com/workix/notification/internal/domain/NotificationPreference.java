package com.workix.notification.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * Whether a user wants one type of notification in the app and by email. Without a row the type is on in the app and
 * emailed when that is its default. In the app, notifications about Critical items ignore the choice (sub-task
 * 11.1.3); email can always be turned off (sub-task 11.2.3).
 */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference extends OrganizationOwnedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40, updatable = false)
    private NotificationType type;

    @Column(name = "in_app_enabled", nullable = false)
    private boolean inAppEnabled = true;

    /** Empty while the user never chose, so a changed default reaches them. */
    @Column(name = "email_enabled")
    private Boolean emailEnabled;

    protected NotificationPreference() {
    }

    /** The defaults, for {@link #choose} to change. */
    public NotificationPreference(UUID userId, NotificationType type) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.type = Objects.requireNonNull(type, "type");
    }

    /** @param email empty to leave it as it is */
    public void choose(boolean inApp, Boolean email) {
        inAppEnabled = inApp;
        if (email != null) {
            emailEnabled = email;
        }
    }

    public UUID getUserId() {
        return userId;
    }

    public NotificationType getType() {
        return type;
    }

    public boolean isInAppEnabled() {
        return inAppEnabled;
    }

    public boolean isEmailEnabled() {
        return emailEnabled != null ? emailEnabled : type.emailByDefault();
    }
}
