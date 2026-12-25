package com.workix.failureanalysis.internal.service;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Until US-10.2 records investigations none can be complete, so a report that requires one stays RESOLVED instead of
 * closing without it (FR-05). US-10.2 replaces this class.
 */
@Component
class NoInvestigationsYet implements Investigations {

    @Override
    public Set<UUID> completed(Collection<UUID> failureReportIds) {
        return Set.of();
    }
}
