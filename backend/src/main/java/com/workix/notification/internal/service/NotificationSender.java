package com.workix.notification.internal.service;

import com.workix.notification.internal.domain.Notification;
import com.workix.notification.internal.domain.NotificationContent;
import com.workix.notification.internal.domain.NotificationPreferenceRepository;
import com.workix.notification.internal.domain.NotificationRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Writes in-app notifications (US-11.1, sub-task 11.1.1). It is only called from listeners that run after the
 * business change was committed and from jobs, so a change that rolls back notifies nobody. Sending the same event
 * again adds nothing for people who already have it.
 */
@Component
class NotificationSender {

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;

    NotificationSender(NotificationRepository notifications, NotificationPreferenceRepository preferences) {
        this.notifications = notifications;
        this.preferences = preferences;
    }

    /**
     * Notifies the recipients who want this type; about a Critical item, all of them (sub-task 11.1.3).
     *
     * @param recipientIds active users of the current organization
     * @return how many notifications were written
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int send(NotificationContent content, Collection<UUID> recipientIds) {
        Set<UUID> recipients = new LinkedHashSet<>(recipientIds);
        if (recipients.isEmpty()) {
            return 0;
        }
        if (!content.critical()) {
            recipients.removeAll(preferences.findOptedOut(content.type(), recipientIds));
        }
        recipients.removeAll(notifications.findRecipients(content.sourceEventId(), content.type()));
        List<Notification> created = recipients.stream().map(id -> new Notification(id, content)).toList();
        notifications.saveAllAndFlush(created);
        return created.size();
    }
}
