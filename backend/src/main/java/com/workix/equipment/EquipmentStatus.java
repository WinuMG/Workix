package com.workix.equipment;

/**
 * The operational status of a piece of equipment (FR-02). Downtime and work orders change it automatically in later
 * sprints; {@link #RETIRED} is final and makes the equipment read-only.
 */
public enum EquipmentStatus {

    RUNNING,
    STOPPED,
    UNDER_MAINTENANCE,
    RETIRED
}
