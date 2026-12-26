package com.workix.analytics.internal.reports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/** What kind of file a report is exported as: CSV for a spreadsheet (US-12.3) or PDF to read and share (US-12.4). */
public enum ReportFormat {

    CSV("text/csv;charset=UTF-8"),
    PDF("application/pdf");

    private final String contentType;

    ReportFormat(String contentType) {
        this.contentType = contentType;
    }

    String contentType() {
        return contentType;
    }

    /** {@code csv} or {@code pdf}: the value in the API and the end of the file name. */
    @JsonValue
    public String extension() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    static ReportFormat of(String extension) {
        return valueOf(extension.toUpperCase(Locale.ROOT));
    }
}
