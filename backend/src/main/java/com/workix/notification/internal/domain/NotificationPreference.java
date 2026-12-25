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
 * Whether a user wants one type of notification in the app. Without a row the type is on. Notifications about
 * Critical items ignore it (sub-task 11.1.3). Email preferences come with US-11.2.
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
    private boolean inAppEnabled;

    protected NotificationPreference() {
    }

    public NotificationPreference(UUID userId, NotificationType type, boolean inAppEnabled) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.type = Objects.requireNonNull(type, "type");
        this.inAppEnabled = inAppEnabled;
    }

    public void setInAppEnabled(boolean inAppEnabled) {
        this.inAppEnabled = inAppEnabled;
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
}
