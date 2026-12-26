package com.workix.audit.internal;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One audit entry before it is stored: who did what to which record, with the changed values (US-14.1). Built from
 * a module event; the time, IP address and request id are added when it is stored.
 *
 * @param actorId the user who did it; {@code null} to take the logged-in user of the current request, if any
 * @param changes changed fields, before and after
 * @param details context that is not a change, for example the reason given
 */
record AuditEntry(UUID eventId, UUID organizationId, UUID actorId, String entityType, UUID entityId, String action,
        Map<String, Change> changes, Map<String, Object> details) {

    AuditEntry {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(organizationId, "organizationId");
        Objects.requireNonNull(entityType, "entityType");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(action, "action");
        changes = Map.copyOf(changes);
        details = Map.copyOf(details);
    }

    /** One changed field. Either side may be {@code null}: the field had no value, or has none now. */
    record Change(Object before, Object after) {
    }

    static Builder of(UUID eventId, UUID organizationId, String entityType, UUID entityId, String action) {
        return new Builder(eventId, organizationId, entityType, entityId, action);
    }

    static final class Builder {

        private final UUID eventId;
        private final UUID organizationId;
        private final String entityType;
        private final UUID entityId;
        private final String action;
        private UUID actorId;
        private final Map<String, Change> changes = new LinkedHashMap<>();
        private final Map<String, Object> details = new LinkedHashMap<>();

        private Builder(UUID eventId, UUID organizationId, String entityType, UUID entityId, String action) {
            this.eventId = eventId;
            this.organizationId = organizationId;
            this.entityType = entityType;
            this.entityId = entityId;
            this.action = action;
        }

        Builder actor(UUID actorId) {
            this.actorId = actorId;
            return this;
        }

        /** Adds the field only when the value really changed. Collections are compared as sets. */
        Builder change(String field, Object before, Object after) {
            if (!same(before, after)) {
                changes.put(field, new Change(before, after));
            }
            return this;
        }

        /** Adds context; {@code null} values are left out. */
        Builder detail(String name, Object value) {
            if (value != null) {
                details.put(name, value);
            }
            return this;
        }

        AuditEntry build() {
            return new AuditEntry(eventId, organizationId, actorId, entityType, entityId, action, changes, details);
        }

        private static boolean same(Object before, Object after) {
            if (before instanceof Collection<?> a && after instanceof Collection<?> b) {
                return a.size() == b.size() && a.containsAll(b);
            }
            return Objects.equals(before, after);
        }
    }
}
