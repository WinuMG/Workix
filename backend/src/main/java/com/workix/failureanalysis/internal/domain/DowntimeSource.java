package com.workix.failureanalysis.internal.domain;

/** How a downtime event came about. */
public enum DowntimeSource {

    /** Opened automatically by a breakdown report that stopped the equipment. */
    BREAKDOWN,
    /** Recorded by a person. */
    MANUAL,
    /** The second part of an event that was split in two. */
    SPLIT
}
