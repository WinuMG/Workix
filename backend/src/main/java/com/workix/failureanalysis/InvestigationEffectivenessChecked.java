package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * It is known whether a completed investigation solved the problem (US-10.6). After RECURRED the investigation is open
 * again, which {@link InvestigationReopened} announces too.
 *
 * @param number          the investigation's number
 * @param failureReportId the similar failure; empty when there was none
 */
public record InvestigationEffectivenessChecked(UUID eventId, UUID organizationId, UUID investigationId, long number,
        EffectivenessOutcome outcome, UUID failureReportId) implements OrganizationScopedEvent {
}
