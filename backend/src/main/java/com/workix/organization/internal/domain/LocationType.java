package com.workix.organization.internal.domain;

/** The levels of the location hierarchy (FR-02): site, then area, then production line. */
public enum LocationType {

    SITE(null),
    AREA(SITE),
    PRODUCTION_LINE(AREA);

    private final LocationType parentType;

    LocationType(LocationType parentType) {
        this.parentType = parentType;
    }

    /** The type a location of this type must be placed under; {@code null} for a site, which has no parent. */
    public LocationType parentType() {
        return parentType;
    }
}
