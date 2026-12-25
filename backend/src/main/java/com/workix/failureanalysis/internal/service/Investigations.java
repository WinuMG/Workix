package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.domain.FailureReport;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What the failure report lifecycle needs from investigations (US-06.3, US-10.1, US-10.2): which investigation covers a
 * report, and opening one when a report needs it. A report covered by an investigation that is still to be done
 * cannot close.
 */
public interface Investigations {

    /** Of these failure reports, the ones an investigation covers, with that investigation. */
    Map<UUID, Coverage> coverage(Collection<UUID> failureReportIds);

    /**
     * A breakdown was reported (inside the reporting transaction): it joins an open investigation of the same kind of
     * failure on the same equipment, or raises a repeat failure (US-10.1), or opens an investigation when its ratings
     * require one (FR-05).
     */
    void reportFiled(FailureReport report);

    /** The ratings were corrected: a report that now requires an investigation and has none gets one. */
    void ratingsChanged(FailureReport report);

    /**
     * The investigation covering a report.
     *
     * @param number shown as INV-000042
     */
    record Coverage(UUID investigationId, long number, InvestigationStatus status) {
    }
}
