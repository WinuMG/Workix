package com.workix.failureanalysis;

/** The kind of root cause an investigation found (the 6M of a fishbone diagram). */
public enum RootCauseCategory {

    /** The equipment itself: wear, design, a failed part. */
    MACHINE,
    /** How the work is done: procedure, settings, maintenance plan. */
    METHOD,
    /** Raw material, consumables or spare parts. */
    MATERIAL,
    /** People: training, staffing, a mistake. */
    MAN,
    /** Measuring and inspection: wrong readings, missing checks. */
    MEASUREMENT,
    /** Surroundings: heat, dust, humidity, power supply. */
    ENVIRONMENT
}
