package com.workix.failureanalysis;

/** What became of a completed investigation (US-10.6). */
public enum EffectivenessOutcome {

    /** No similar failure in the verification window. */
    EFFECTIVE,
    /** A similar failure happened again; the investigation was reopened. */
    RECURRED
}
