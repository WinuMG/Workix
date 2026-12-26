package com.workix.notification.internal.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * What a notification says, the same for every recipient.
 *
 * @param critical      about a Critical item: it reaches people who turned the type off (sub-task 11.1.3)
 * @param sourceEventId identifies the event; each recipient gets it once, however often it is delivered
 */
public record NotificationContent(NotificationType type, boolean critical, String title, String message,
        NotificationTarget targetType, UUID targetId, UUID sourceEventId) {

    public NotificationContent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(targetType, "targetType");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(sourceEventId, "sourceEventId");
    }
}
