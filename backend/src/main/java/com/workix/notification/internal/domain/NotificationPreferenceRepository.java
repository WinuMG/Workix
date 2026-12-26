package com.workix.notification.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {

    List<NotificationPreference> findByUserId(UUID userId);

    /** Which of these users turned the type off. */
    @Query("select p.userId from NotificationPreference p where p.type = :type and p.inAppEnabled = false "
            + "and p.userId in :userIds")
    Set<UUID> findOptedOut(@Param("type") NotificationType type, @Param("userIds") Collection<UUID> userIds);
}
