package com.workix.failureanalysis;

/** The failure categories of FR-05. */
public enum FailureCategory {

    MECHANICAL("Mechanical"),
    ELECTRICAL("Electrical"),
    HYDRAULIC("Hydraulic"),
    PNEUMATIC("Pneumatic"),
    THERMAL("Thermal"),
    OPERATIONAL("Operational"),
    ENVIRONMENTAL("Environmental"),
    UNKNOWN("Unknown");

    private final String label;

    FailureCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
