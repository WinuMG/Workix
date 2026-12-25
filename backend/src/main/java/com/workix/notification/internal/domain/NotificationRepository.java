package com.workix.notification.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Every query names the recipient: a notification is only ever shown to the person it was sent to. */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Page<Notification> findByRecipientId(UUID recipientId, Pageable pageable);

    Page<Notification> findByRecipientIdAndReadAtIsNull(UUID recipientId, Pageable pageable);

    long countByRecipientIdAndReadAtIsNull(UUID recipientId);

    /** Locked, so two clicks at the same moment wait for each other instead of failing with a stale version. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.id = :id and n.recipientId = :recipientId")
    Optional<Notification> findOwnLocked(@Param("id") UUID id, @Param("recipientId") UUID recipientId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n set n.readAt = :readAt, n.updatedAt = :readAt, n.version = n.version + 1
            where n.recipientId = :recipientId and n.readAt is null and n.createdAt <= :upTo""")
    int markAllRead(@Param("recipientId") UUID recipientId, @Param("upTo") Instant upTo,
            @Param("readAt") Instant readAt);

    /** Who already got a notification of this type for the event. */
    @Query("select n.recipientId from Notification n where n.sourceEventId = :sourceEventId and n.type = :type")
    Set<UUID> findRecipients(@Param("sourceEventId") UUID sourceEventId, @Param("type") NotificationType type);
}
