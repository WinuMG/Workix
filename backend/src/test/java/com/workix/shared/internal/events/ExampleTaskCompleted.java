package com.workix.shared.internal.events;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/** Example module event for {@link SharedEventsModuleIT}. */
public record ExampleTaskCompleted(UUID eventId, UUID organizationId, String taskName)
        implements OrganizationScopedEvent {
}
