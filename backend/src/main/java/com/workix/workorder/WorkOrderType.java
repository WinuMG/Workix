package com.workix.workorder;

/** The two maintenance types of FR-03. */
public enum WorkOrderType {

    /** Planned work from a schedule (or created manually) to lower the risk of failure. */
    PREVENTIVE,
    /** Repair of an existing problem or failure. */
    CORRECTIVE
}
