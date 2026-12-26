package com.workix.analytics.internal.reports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.workix.shared.error.NotFoundException;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** The reports that can be exported (US-12.3). In the API they go by their {@link #slug()}. */
public enum ReportType {

    EQUIPMENT_HISTORY("Equipment history", Filter.EQUIPMENT),
    DOWNTIME("Downtime", Filter.EQUIPMENT, Filter.DEPARTMENT),
    /** Compliance, backlog, MTTR and MTBF. */
    MAINTENANCE_PERFORMANCE("Maintenance performance", Filter.EQUIPMENT),
    INVENTORY_MOVEMENTS("Inventory movements", Filter.PART),
    /** Its period is about due dates and may be left out. */
    CAPA_STATUS("CAPA status", Filter.EQUIPMENT, Filter.STATUS);

    /** What a report can be limited to, next to its period. */
    enum Filter {
        EQUIPMENT,
        DEPARTMENT,
        PART,
        STATUS
    }

    private final String title;
    private final Set<Filter> filters;

    ReportType(String title, Filter first, Filter... more) {
        this.title = title;
        this.filters = EnumSet.of(first, more);
    }

    public String title() {
        return title;
    }

    /** For example {@code equipment-history}. */
    @JsonValue
    public String slug() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    boolean supports(Filter filter) {
        return filters.contains(filter);
    }

    /** @throws IllegalArgumentException for an unknown slug, which in a request body is a 400 */
    @JsonCreator
    static ReportType fromJson(String slug) {
        for (ReportType type : values()) {
            if (type.slug().equals(slug)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown report type");
    }

    /** @throws NotFoundException for an unknown slug in an address */
    static ReportType fromPath(String slug) {
        try {
            return fromJson(slug);
        } catch (IllegalArgumentException e) {
            throw NotFoundException.of("Report", slug);
        }
    }
}
