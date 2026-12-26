package com.workix.analytics;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * Someone asked for a report file that is made in the background (US-12.4). Analytics makes the file when it receives
 * its own event, after the request was committed; the event registry sends it again when the application stopped in
 * between. The audit trail records who took data out of the system.
 *
 * @param report what was asked for, for example {@code "Downtime"}
 * @param format CSV or PDF
 */
public record ReportExportRequested(UUID eventId, UUID organizationId, UUID exportId, String report, String format,
        UUID requestedBy) implements OrganizationScopedEvent {
}
