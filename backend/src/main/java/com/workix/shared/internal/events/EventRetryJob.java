package com.workix.shared.internal.events;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.modulith.events.core.Staleness;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Re-sends module events whose listeners have not succeeded (specification 8.3, NFR-03, sub-task 01.3.1).
 * <p>
 * Spring Modulith stores one {@code event_publication} row per event and listener, in the same transaction as the
 * business change, and marks it completed when the listener succeeds. A row stays incomplete when the listener
 * threw (status {@code FAILED}) or when the application stopped before the listener finished ({@code PUBLISHED},
 * {@code PROCESSING} or {@code RESUBMITTED} for longer than {@code min-age}). Each run:
 * <ol>
 *   <li>marks deliveries that never finished within {@code min-age} as failed,</li>
 *   <li>re-sends failed events whose last attempt is older than {@code min-age} and that have had fewer than
 *       {@code max-attempts} attempts; the rest are logged once as errors and left for a person,</li>
 *   <li>deletes completed rows older than {@code retention}.</li>
 * </ol>
 * It runs every {@code interval} and once at startup ({@link EventRetryOnStartup}), always under the same lock, so
 * with several instances only one re-sends at a time. Modulith also marks each row "resubmitted" with a
 * conditional update before re-sending it, so a row is never re-sent twice by one run. Listeners must still be
 * idempotent: delivery is at least once.
 * <p>
 * Modulith's own {@code republish-outstanding-events-on-restart} stays off: every starting instance would re-send
 * every incomplete event, including ones another instance is delivering at that moment.
 */
public class EventRetryJob {

    static final String LOCK_NAME = "event-publication-retry";

    private static final Logger log = LoggerFactory.getLogger(EventRetryJob.class);

    private final EventPublicationRegistry registry;
    private final FailedEventPublications failedPublications;
    private final CompletedEventPublications completedPublications;
    private final EventRetryProperties properties;
    private final Clock clock;
    /** Events already reported as given up, so each is logged once per instance instead of every run. */
    private final Set<UUID> reportedAsGivenUp = ConcurrentHashMap.newKeySet();

    EventRetryJob(EventPublicationRegistry registry, FailedEventPublications failedPublications,
            CompletedEventPublications completedPublications, EventRetryProperties properties, Clock clock) {
        this.registry = registry;
        this.failedPublications = failedPublications;
        this.completedPublications = completedPublications;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${workix.events.retry.interval:1m}",
            initialDelayString = "${workix.events.retry.interval:1m}")
    @SchedulerLock(name = LOCK_NAME,
            lockAtMostFor = "${workix.events.retry.lock-at-most-for:PT10M}",
            lockAtLeastFor = "${workix.events.retry.lock-at-least-for:PT30S}")
    public void resendIncompleteEvents() {
        Staleness unfinishedAfterMinAge = status -> properties.minAge();
        registry.markStalePublicationsFailed(unfinishedAfterMinAge);

        Instant lastAttemptBefore = clock.instant().minus(properties.minAge());
        failedPublications.resubmit(ResubmissionOptions.defaults()
                .withMinAge(properties.minAge())
                .withBatchSize(properties.batchSize())
                .withFilter(publication -> publication.getLastPublicationDate().isBefore(lastAttemptBefore)
                        && attemptsLeft(publication)));

        completedPublications.deletePublicationsOlderThan(properties.retention());
    }

    private boolean attemptsLeft(EventPublication publication) {
        if (publication.getCompletionAttempts() < properties.maxAttempts()) {
            return true;
        }
        if (reportedAsGivenUp.add(publication.getIdentifier())) {
            // Ids and types only: the event payload can contain business data.
            log.error("Giving up on event publication {} ({} for listener {}) after {} attempts; it stays in "
                            + "event_publication with status FAILED until it is handled manually.",
                    publication.getIdentifier(), publication.getEvent().getClass().getName(),
                    listenerOf(publication), publication.getCompletionAttempts());
        }
        return false;
    }

    private static String listenerOf(EventPublication publication) {
        return publication instanceof org.springframework.modulith.events.core.TargetEventPublication target
                ? target.getTargetIdentifier().getValue()
                : "?";
    }
}
