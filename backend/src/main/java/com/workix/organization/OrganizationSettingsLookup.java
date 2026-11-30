package com.workix.organization;

import java.math.BigDecimal;
import java.time.ZoneId;

/**
 * Read access to the current organization's settings for other modules (specification 8.2). An organization that
 * has no settings yet uses the specification's defaults.
 */
public interface OrganizationSettingsLookup {

    /** The factory's time zone, for "today" and local times (FR-01). */
    ZoneId timeZone();

    /** The weights of the priority score (FR-07); they add up to exactly 1.00. */
    PriorityWeights priorityWeights();

    /** Weights of the five priority factors (FR-07): equipment criticality, severity, impact, safety, urgency. */
    record PriorityWeights(BigDecimal criticality, BigDecimal severity, BigDecimal impact, BigDecimal safety,
            BigDecimal urgency) {
    }
}
