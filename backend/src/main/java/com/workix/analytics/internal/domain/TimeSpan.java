package com.workix.analytics.internal.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** The time from {@code start} up to, not including, {@code end}. An end before the start makes it empty. */
public record TimeSpan(Instant start, Instant end) {

    public TimeSpan {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (end.isBefore(start)) {
            end = start;
        }
    }

    /** The part of this span that lies inside {@code other}; empty when they do not meet. */
    public TimeSpan clipTo(TimeSpan other) {
        return new TimeSpan(start.isAfter(other.start) ? start : other.start,
                end.isBefore(other.end) ? end : other.end);
    }

    public boolean contains(Instant moment) {
        return !moment.isBefore(start) && moment.isBefore(end);
    }

    public boolean isEmpty() {
        return start.equals(end);
    }

    public Duration duration() {
        return Duration.between(start, end);
    }
}
