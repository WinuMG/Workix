package com.workix.shared.internal.events;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Objects;

/**
 * Settings under {@code workix.events.retry}: how {@link EventRetryJob} re-sends events whose listeners have not
 * succeeded.
 *
 * @param interval    pause between two runs of the job
 * @param minAge      an event is only re-sent when its last delivery attempt is at least this old. Must be longer
 *                    than the slowest listener: a delivery still running on another instance is otherwise sent a
 *                    second time. Also the time after which a delivery that never finished (crash, restart) counts
 *                    as failed.
 * @param maxAttempts deliveries (first one included) before the job gives up on an event; it is then logged as an
 *                    error and left in {@code event_publication} for a person to look at
 * @param batchSize   events re-sent per run at most
 * @param onStartup   also run once when the application has started ("re-sent at startup", specification 8.3)
 * @param retention   completed events are deleted after this long
 */
@ConfigurationProperties("workix.events.retry")
public record EventRetryProperties(
        @DefaultValue("1m") Duration interval,
        @DefaultValue("5m") Duration minAge,
        @DefaultValue("12") int maxAttempts,
        @DefaultValue("100") int batchSize,
        @DefaultValue("true") boolean onStartup,
        @DefaultValue("7d") Duration retention) {

    public EventRetryProperties {
        requirePositive(interval, "interval");
        // Zero would switch off the detection of deliveries that never finished (Modulith treats 0 as "not set").
        requirePositive(minAge, "min-age");
        requirePositive(retention, "retention");
        if (maxAttempts < 1 || batchSize < 1) {
            throw new IllegalArgumentException("workix.events.retry.max-attempts and batch-size must be at least 1");
        }
    }

    private static void requirePositive(Duration duration, String name) {
        if (Objects.requireNonNull(duration, name).isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("workix.events.retry." + name + " must be positive");
        }
    }
}
