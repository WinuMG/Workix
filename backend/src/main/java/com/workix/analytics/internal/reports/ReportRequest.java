package com.workix.analytics.internal.reports;

/**
 * A report that can be made: its parameters were checked and its period is filled in.
 *
 * @param summary the parameters in words, for example {@code "1 Oct 2026 to 31 Oct 2026, PRS-01 Hydraulic press"}
 */
record ReportRequest(ReportType type, ReportParameters parameters, String summary) {
}
