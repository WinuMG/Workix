package com.workix.shared.internal.events;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * How many module events still have to reach a listener, as the metric {@code workix.event.publications} (US-01.2).
 * {@code state="failed"}: the last attempt failed, so {@link EventRetryJob} tries again or has given up.
 * {@code state="waiting"}: on its way. Counted in the database whenever the metrics are read, so every instance
 * reports the same numbers.
 */
class EventPublicationMetrics implements MeterBinder {

    static final String NAME = "workix.event.publications";

    private final JdbcClient jdbc;

    EventPublicationMetrics(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        gauge(registry, "waiting", "select count(*) from event_publication where completion_date is null "
                + "and status is distinct from 'FAILED'");
        gauge(registry, "failed", "select count(*) from event_publication where completion_date is null "
                + "and status = 'FAILED'");
    }

    private void gauge(MeterRegistry registry, String state, String count) {
        Gauge.builder(NAME, () -> jdbc.sql(count).query(Long.class).single())
                .description("Module events that have not reached their listener yet")
                .tag("state", state)
                .register(registry);
    }
}
