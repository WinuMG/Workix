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

    /**
     * How many failures of the same equipment and category within {@link #repeatFailureWindowDays()} count as a
     * repeat failure that must be investigated (US-10.1, default 3).
     */
    int repeatFailureThreshold();

    /** The window, in days, in which {@link #repeatFailureThreshold()} failures make a repeat failure (default 30). */
    int repeatFailureWindowDays();

    /** How many days before its due date a preventive work order is created (FR-03, default 7). */
    int pmLeadTimeDays();

    /** How many days after its due date preventive maintenance counts as overdue (FR-03, default 0). */
    int pmGracePeriodDays();

    /** Weights of the five priority factors (FR-07): equipment criticality, severity, impact, safety, urgency. */
    record PriorityWeights(BigDecimal criticality, BigDecimal severity, BigDecimal impact, BigDecimal safety,
            BigDecimal urgency) {
    }
}
