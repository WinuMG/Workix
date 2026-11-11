package com.workix.shared.internal.events;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * Re-sends incomplete events once the application has started, through the locked {@link EventRetryJob} (a
 * separate bean, so the call goes through the lock). With several instances starting together, only the one that
 * gets the lock re-sends.
 */
class EventRetryOnStartup {

    private final EventRetryJob job;

    EventRetryOnStartup(EventRetryJob job) {
        this.job = job;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resendAfterStartup() {
        job.resendIncompleteEvents();
    }
}
