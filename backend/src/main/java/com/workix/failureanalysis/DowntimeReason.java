package com.workix.failureanalysis;

/**
 * Why a piece of equipment was down (US-06.2). Planned reasons are downtime the factory chose; the rest is unplanned
 * and counts against reliability (MTBF, availability).
 */
public enum DowntimeReason {

    BREAKDOWN(false),
    PLANNED_MAINTENANCE(true),
    SETUP_CHANGEOVER(true),
    WAITING_FOR_PARTS(false),
    WAITING_FOR_TECHNICIAN(false),
    MATERIAL_SHORTAGE(false),
    UTILITY_FAILURE(false),
    QUALITY_ISSUE(false),
    OPERATOR_UNAVAILABLE(false),
    /** Needs a note saying what happened. */
    OTHER(false);

    private final boolean planned;

    DowntimeReason(boolean planned) {
        this.planned = planned;
    }

    public boolean planned() {
        return planned;
    }
}
