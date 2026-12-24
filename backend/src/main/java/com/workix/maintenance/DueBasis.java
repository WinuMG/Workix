package com.workix.maintenance;

/** What a preventive schedule's next due date is counted from once its work is done (FR-03). */
public enum DueBasis {

    /** The day the work was completed plus the interval: late work moves the schedule. The default. */
    FLOATING,
    /** The previous due date plus the interval: the schedule keeps its calendar however late the work was. */
    FIXED
}
