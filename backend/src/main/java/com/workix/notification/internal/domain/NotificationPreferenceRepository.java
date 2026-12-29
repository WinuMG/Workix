package com.workix.notification.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {

    List<NotificationPreference> findByUserId(UUID userId);

    /** What these users chose for the type; users who never chose are missing. */
    List<NotificationPreference> findByTypeAndUserIdIn(NotificationType type, Collection<UUID> userIds);
}
