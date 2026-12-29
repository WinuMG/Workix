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

    /**
     * @param inApp {@code false}: in the app only notifications of this type about Critical items
     * @param email whether this type is emailed; empty when saving to leave it as it is
     */
    public record Preference(NotificationType type, boolean inApp, Boolean email) {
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

    /** The types that can concern the user, with the choice or the default for each. */
    @Transactional(readOnly = true)
    public List<Preference> preferences() {
        CurrentUser user = currentUser.require();
        Map<NotificationType, NotificationPreference> stored = stored(user.userId());
        return Arrays.stream(NotificationType.values())
                .filter(type -> type.concerns(user.permissions()))
                .map(type -> stored.getOrDefault(type, new NotificationPreference(user.userId(), type)))
                .map(preference -> new Preference(preference.getType(), preference.isInAppEnabled(),
                        preference.isEmailEnabled()))
                .toList();
    }

    /** Saves the given choices; types that are not mentioned stay as they are. */
    @Transactional
    public List<Preference> savePreferences(List<Preference> choices) {
        UUID me = me();
        Map<NotificationType, NotificationPreference> stored = stored(me);
        for (Preference choice : choices) {
            stored.computeIfAbsent(choice.type(), type -> new NotificationPreference(me, type))
                    .choose(choice.inApp(), choice.email());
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
