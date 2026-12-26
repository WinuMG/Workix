package com.workix.failureanalysis;

/** Corrective or preventive action (CAPA, US-10.4). */
public enum CapaActionType {

    /** Removes the cause of this failure. */
    CORRECTIVE,
    /** Keeps it from happening again, here or on similar equipment. */
    PREVENTIVE
}
