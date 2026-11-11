package com.workix.shared.tenant;

import java.util.UUID;

/**
 * An application event about one organization's data. Listeners annotated with
 * {@code @ApplicationModuleListener} run inside {@link TenantContext#runAs} for {@link #organizationId()}, both on
 * first delivery and when the event registry re-sends the event after a failure or restart. The organization comes
 * from the stored event itself, because a re-sent event has no request (and no access token) behind it.
 * <pre>{@code
 * public record WorkOrderCreated(UUID eventId, UUID organizationId, UUID workOrderId)
 *         implements OrganizationScopedEvent {
 * }
 * }</pre>
 */
public interface OrganizationScopedEvent {

    /** The organization whose data the event is about. */
    UUID organizationId();
}
