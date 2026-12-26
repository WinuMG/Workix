package com.workix.analytics.internal.reports;

import com.workix.failureanalysis.CapaActionStatus;

import java.time.LocalDate;
import java.util.UUID;

/**
 * What a report is about; {@code null} means "any". Days are in the factory's time zone, both inclusive.
 *
 * @param status only for the CAPA report
 */
public record ReportParameters(LocalDate from, LocalDate to, UUID equipmentId, UUID departmentId, UUID partId,
        CapaActionStatus status) {

    ReportParameters during(LocalDate newFrom, LocalDate newTo) {
        return new ReportParameters(newFrom, newTo, equipmentId, departmentId, partId, status);
    }
}
