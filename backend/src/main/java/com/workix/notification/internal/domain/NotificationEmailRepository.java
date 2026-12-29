package com.workix.notification.internal.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface NotificationEmailRepository extends JpaRepository<NotificationEmail, UUID> {

    /** What should be sent by now, longest waiting first. */
    @Query("select e.id from NotificationEmail e where e.status = EmailStatus.PENDING and e.nextAttemptAt <= :now "
            + "order by e.nextAttemptAt, e.id")
    List<UUID> findDue(@Param("now") Instant now, Limit limit);

    /** Who already has an email of this type for the event. */
    @Query("select e.recipientId from NotificationEmail e where e.sourceEventId = :sourceEventId and e.type = :type")
    Set<UUID> findRecipients(@Param("sourceEventId") UUID sourceEventId, @Param("type") NotificationType type);

    /** Finished ones only: what still waits is never lost, however long the mail server is away. */
    @Modifying
    @Query("delete from NotificationEmail e where e.status <> EmailStatus.PENDING and e.createdAt < :before")
    int deleteFinishedBefore(@Param("before") Instant before);
}
