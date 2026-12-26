package com.workix.analytics;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A report file that was made in the background is ready to download, or could not be made (US-12.4). Whoever asked
 * for it is notified.
 *
 * @param report  the report, for example {@code "Downtime"}
 * @param summary what it is about, for example {@code "1 Oct 2026 to 31 Oct 2026"}
 * @param ready   {@code false} when it could not be made
 */
public record ReportExportFinished(UUID eventId, UUID organizationId, UUID exportId, String report, String summary,
        UUID requestedBy, boolean ready) implements OrganizationScopedEvent {
}
