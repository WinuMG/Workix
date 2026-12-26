package com.workix.audit.internal;

import com.workix.audit.internal.AuditLog.StoredEntry;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Names for the ids in audit entries (US-14.2), read with the entries, so that whoever may open the audit log can read
 * it without the right to manage users.
 */
@Component
class AuditNames {

    static final String USER = AuditEventListeners.USER;

    /** Changed values and details that hold the ids of users. */
    private static final Set<String> USER_FIELDS = Set.of("leadTechnicianId", "helperIds");

    private final AuditLog log;
    private final UserDirectory users;

    AuditNames(AuditLog log, UserDirectory users) {
        this.log = log;
        this.users = users;
    }

    /**
     * An entry with its names.
     *
     * @param actorName empty for the system
     * @param itemLabel the record, for example {@code WO-000012}; empty when it is not known
     * @param people    names of the users in the changes and details, by id
     */
    record NamedEntry(StoredEntry entry, String actorName, String itemLabel, Map<UUID, String> people) {
    }

    List<NamedEntry> name(List<StoredEntry> entries) {
        Set<UUID> userIds = new HashSet<>();
        for (StoredEntry entry : entries) {
            userIds.add(entry.actorId());
            if (USER.equals(entry.entityType())) {
                userIds.add(entry.entityId());
            }
            userIds.addAll(usersIn(entry));
        }
        userIds.remove(null);
        Map<UUID, UserSummary> found = userIds.isEmpty() ? Map.of() : users.findUsers(userIds);
        Map<UUID, String> labels = log.itemLabels(entries);
        return entries.stream().map(entry -> {
            Map<UUID, String> people = new HashMap<>();
            usersIn(entry).stream().filter(found::containsKey)
                    .forEach(id -> people.put(id, found.get(id).fullName()));
            return new NamedEntry(entry, fullName(found, entry.actorId()),
                    USER.equals(entry.entityType()) ? fullName(found, entry.entityId())
                            : labels.get(entry.entityId()), people);
        }).toList();
    }

    /** Everyone who did something that was recorded, by name: who the log can be filtered by. */
    List<UserSummary> actors() {
        Set<UUID> ids = log.actorIds();
        return ids.isEmpty() ? List.of() : users.findUsers(ids).values().stream()
                .sorted(Comparator.comparing(UserSummary::fullName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(UserSummary::email)).toList();
    }

    private static String fullName(Map<UUID, UserSummary> found, UUID id) {
        UserSummary user = id == null ? null : found.get(id);
        return user == null ? null : user.fullName();
    }

    private static Set<UUID> usersIn(StoredEntry entry) {
        Set<UUID> ids = new HashSet<>();
        for (String field : USER_FIELDS) {
            collect(entry.details().get(field), ids);
            if (entry.changes().get(field) instanceof Map<?, ?> sides) {
                collect(sides.get("before"), ids);
                collect(sides.get("after"), ids);
            }
        }
        return ids;
    }

    private static void collect(Object value, Set<UUID> ids) {
        if (value instanceof Collection<?> several) {
            several.forEach(each -> collect(each, ids));
        } else if (value instanceof String text) {
            try {
                ids.add(UUID.fromString(text));
            } catch (IllegalArgumentException e) {
                // Not an id: shown as it is.
            }
        }
    }
}
