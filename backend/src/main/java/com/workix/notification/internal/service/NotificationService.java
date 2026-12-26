package com.workix.notification.internal.service;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.notification.internal.domain.Notification;
import com.workix.notification.internal.domain.NotificationPreference;
import com.workix.notification.internal.domain.NotificationPreferenceRepository;
import com.workix.notification.internal.domain.NotificationRepository;
import com.workix.notification.internal.domain.NotificationType;
import com.workix.shared.error.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The logged-in user's own notifications (US-11.1, sub-tasks 11.1.2 and 11.1.3): list them, count and read them, and
 * choose which types to get. Everybody has notifications, so this needs no permission; someone else's notification
 * is not found.
 */
@Service
public class NotificationService {

    /** Newest first; the id makes the order total, so paging never repeats or skips one. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final NotificationRepository notifications;
    private final NotificationPreferenceRepository preferences;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    NotificationService(NotificationRepository notifications, NotificationPreferenceRepository preferences,
            CurrentUserProvider currentUser, Clock clock) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** @param inApp {@code false}: only notifications of this type about Critical items */
    public record Preference(NotificationType type, boolean inApp) {
    }

    @Transactional(readOnly = true)
    public Page<Notification> list(boolean unreadOnly, Pageable pageable) {
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return unreadOnly
                ? notifications.findByRecipientIdAndReadAtIsNull(me(), page)
                : notifications.findByRecipientId(me(), page);
    }

    @Transactional(readOnly = true)
    public long unreadCount() {
        return notifications.countByRecipientIdAndReadAtIsNull(me());
    }

    @Transactional
    public Notification markRead(UUID id) {
        Notification notification = notifications.findOwnLocked(id, me())
                .orElseThrow(() -> NotFoundException.of("Notification", id));
        notification.markRead(clock.instant());
        return notification;
    }

    /**
     * Marks everything as read that was there at {@code upTo}, so one that arrives while the user clicks stays unread.
     *
     * @param upTo the newest notification the user saw; {@code null} for all
     * @return how many were unread
     */
    @Transactional
    public int markAllRead(Instant upTo) {
        Instant now = clock.instant();
        return notifications.markAllRead(me(), upTo != null ? upTo : now, now);
    }

    /** The types that can concern the user, with the choice for each (on unless turned off). */
    @Transactional(readOnly = true)
    public List<Preference> preferences() {
        CurrentUser user = currentUser.require();
        Map<NotificationType, NotificationPreference> stored = stored(user.userId());
        return Arrays.stream(NotificationType.values())
                .filter(type -> type.concerns(user.permissions()))
                .map(type -> new Preference(type, !stored.containsKey(type) || stored.get(type).isInAppEnabled()))
                .toList();
    }

    /** Saves the given choices; types that are not mentioned stay as they are. */
    @Transactional
    public List<Preference> savePreferences(List<Preference> choices) {
        UUID me = me();
        Map<NotificationType, NotificationPreference> stored = stored(me);
        for (Preference choice : choices) {
            NotificationPreference preference = stored.computeIfAbsent(choice.type(),
                    type -> new NotificationPreference(me, type, choice.inApp()));
            preference.setInAppEnabled(choice.inApp());
        }
        preferences.saveAllAndFlush(stored.values());
        return preferences();
    }

    private Map<NotificationType, NotificationPreference> stored(UUID userId) {
        Map<NotificationType, NotificationPreference> byType = new EnumMap<>(NotificationType.class);
        preferences.findByUserId(userId).forEach(preference -> byType.put(preference.getType(), preference));
        return byType;
    }

    private UUID me() {
        return currentUser.require().userId();
    }
}
