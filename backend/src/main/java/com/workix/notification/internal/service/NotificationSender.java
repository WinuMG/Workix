package com.workix.notification.internal.service;

import com.workix.notification.internal.domain.Notification;
import com.workix.notification.internal.domain.NotificationContent;
import com.workix.notification.internal.domain.NotificationPreference;
import com.workix.notification.internal.domain.NotificationPreferenceRepository;
import com.workix.notification.internal.domain.NotificationRepository;
import com.workix.notification.internal.domain.NotificationTarget;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Writes notifications for the app (US-11.1, sub-task 11.1.1) and, unless told otherwise, for email (US-11.2). It is
 * only called from listeners that run after the business change was committed and from jobs, so a change that rolls
 * back notifies nobody. Sending the same event again adds nothing for people who already have it.
 */
@Component
class NotificationSender {

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;
    private final EmailOutbox outbox;

    NotificationSender(NotificationRepository notifications, NotificationPreferenceRepository preferences,
            EmailOutbox outbox) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.outbox = outbox;
    }

    /**
     * Notifies the recipients in the app and by email, as each of them chose.
     *
     * @param recipientIds active users of the current organization
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void send(NotificationContent content, Collection<UUID> recipientIds) {
        sendInApp(content, recipientIds);
        outbox.add(content.type(), content.sourceEventId(), new EmailContent(content.title(), content.message(),
                List.of(), 0, linkLabel(content.targetType()), path(content.targetType(), content.targetId())),
                recipientIds);
    }

    /**
     * Notifies the recipients who want this type in the app; about a Critical item, all of them (sub-task 11.1.3).
     *
     * @param recipientIds active users of the current organization
     * @return how many notifications were written
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sendInApp(NotificationContent content, Collection<UUID> recipientIds) {
        Set<UUID> recipients = new LinkedHashSet<>(recipientIds);
        if (recipients.isEmpty()) {
            return 0;
        }
        if (!content.critical()) {
            preferences.findByTypeAndUserIdIn(content.type(), recipientIds).stream()
                    .filter(preference -> !preference.isInAppEnabled())
                    .map(NotificationPreference::getUserId)
                    .forEach(recipients::remove);
        }
        recipients.removeAll(notifications.findRecipients(content.sourceEventId(), content.type()));
        List<Notification> created = recipients.stream().map(id -> new Notification(id, content)).toList();
        notifications.saveAllAndFlush(created);
        return created.size();
    }

    /** The page of a record. The same paths as in the frontend's {@code notificationsApi.ts}. */
    static String path(NotificationTarget type, UUID id) {
        return switch (type) {
            case WORK_ORDER -> "/work-orders/" + id;
            case FAILURE_REPORT -> "/failures/" + id;
            case INVESTIGATION -> "/investigations/" + id;
            case RECOMMENDATION -> "/recommendations/" + id;
            case SPARE_PART -> "/inventory/parts/" + id;
            case PURCHASE_REQUEST -> "/purchase-requests/" + id;
            case REPORT_EXPORT -> "/reports";
        };
    }

    private static String linkLabel(NotificationTarget type) {
        return switch (type) {
            case WORK_ORDER -> "Open the work order";
            case FAILURE_REPORT -> "Open the breakdown";
            case INVESTIGATION -> "Open the investigation";
            case RECOMMENDATION -> "Open the recommendation";
            case SPARE_PART -> "Open the spare part";
            case PURCHASE_REQUEST -> "Open the purchase request";
            case REPORT_EXPORT -> "Open the reports";
        };
    }
}
