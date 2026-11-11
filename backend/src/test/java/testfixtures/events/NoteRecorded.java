package testfixtures.events;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/** Fixture module event, shaped like real ones: a unique event id, the organization and the record id. */
public record NoteRecorded(UUID eventId, UUID organizationId, UUID noteId) implements OrganizationScopedEvent {
}
