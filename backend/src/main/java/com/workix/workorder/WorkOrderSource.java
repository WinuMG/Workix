package com.workix.workorder;

/** How a work order came about (FR-04). */
public enum WorkOrderSource {

    /** Created by a maintenance manager. */
    MANUAL,
    /** Created for a reported breakdown (FR-05); always corrective. */
    BREAKDOWN,
    /** Created by a preventive schedule when maintenance became due (FR-03); always preventive. */
    SCHEDULE
}
