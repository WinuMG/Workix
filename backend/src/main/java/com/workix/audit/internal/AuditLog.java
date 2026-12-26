package com.workix.audit.internal;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.shared.tenant.TenantContext;
import com.workix.shared.web.RequestMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The audit trail table (US-14.1, sub-tasks 14.1.1 and 14.1.2). Entries are only ever inserted and read: this class
 * has no update or delete, the database refuses both with triggers, and the application's database user only has
 * {@code INSERT} and {@code SELECT} on the table. Plain SQL, so the organization filter is written out in every
 * query.
 */
@Service
class AuditLog {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    AuditLog(JdbcTemplate jdbc, JsonMapper json, CurrentUserProvider currentUser, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** One stored entry, as read back. */
    record StoredEntry(UUID id, Instant occurredAt, UUID actorId, String entityType, UUID entityId, String action,
            Map<String, Object> changes, Map<String, Object> details, String ipAddress, String requestId) {
    }

    /** Filters of the audit log; {@code null} means "any". {@code to} is exclusive. */
    record Filter(String entityType, UUID entityId, UUID actorId, String action, Instant from, Instant to) {
    }

    /**
     * Stores the entry in the current transaction, with the time, the request's IP address and id. An entry for an
     * event that is already stored is skipped, so an event delivered twice is recorded once.
     *
     * @return {@code false} when the event was recorded before
     */
    @Transactional
    public boolean append(AuditEntry entry) {
        UUID organization = requireOrganization();
        if (!organization.equals(entry.organizationId())) {
            throw new IllegalStateException("Cannot write an audit entry of another organization.");
        }
        UUID actor = entry.actorId() != null ? entry.actorId()
                : currentUser.current().filter(user -> organization.equals(user.organizationId()))
                        .map(CurrentUser::userId).orElse(null);
        Instant now = clock.instant();
        int inserted = jdbc.update("""
                        insert into audit_log (id, created_at, organization_id, event_id, actor_id, entity_type,
                                               entity_id, action, changes, details, ip_address, request_id)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?)
                        on conflict (organization_id, event_id) do nothing""",
                uuidV7(now), Timestamp.from(now), organization, entry.eventId(), actor, entry.entityType(),
                entry.entityId(), entry.action(), toJson(changesAsJson(entry.changes())), toJson(entry.details()),
                RequestMetadata.clientIp().orElse(null), RequestMetadata.requestId().orElse(null));
        return inserted == 1;
    }

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<StoredEntry> search(Filter filter, int page, int size) {
        Query query = where(filter);
        query.arguments.add(size);
        query.arguments.add((long) page * size);
        return jdbc.query("select * from audit_log " + query.sql + " order by created_at desc, id desc limit ? offset ?",
                rows(), query.arguments.toArray());
    }

    @Transactional(readOnly = true)
    public long count(Filter filter) {
        Query query = where(filter);
        Long count = jdbc.queryForObject("select count(*) from audit_log " + query.sql, Long.class,
                query.arguments.toArray());
        return count == null ? 0 : count;
    }

    @Transactional(readOnly = true)
    public Optional<StoredEntry> find(UUID id) {
        return jdbc.query("select * from audit_log where organization_id = ? and id = ?", rows(),
                requireOrganization(), id).stream().findFirst();
    }

    private Query where(Filter filter) {
        Query query = new Query();
        query.add("organization_id = ?", requireOrganization());
        query.addIf("entity_type = ?", filter.entityType());
        query.addIf("entity_id = ?", filter.entityId());
        query.addIf("actor_id = ?", filter.actorId());
        query.addIf("action = ?", filter.action());
        query.addIf("created_at >= ?", filter.from() == null ? null : Timestamp.from(filter.from()));
        query.addIf("created_at < ?", filter.to() == null ? null : Timestamp.from(filter.to()));
        return query;
    }

    private RowMapper<StoredEntry> rows() {
        return (row, index) -> new StoredEntry(row.getObject("id", UUID.class),
                row.getTimestamp("created_at").toInstant(), row.getObject("actor_id", UUID.class),
                row.getString("entity_type"), row.getObject("entity_id", UUID.class), row.getString("action"),
                fromJson(row.getString("changes")), fromJson(row.getString("details")), row.getString("ip_address"),
                row.getString("request_id"));
    }

    private static UUID requireOrganization() {
        return TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("The audit log needs an organization scope"));
    }

    /** {@code {"field": {"before": ..., "after": ...}}}, fields sorted. */
    private static Map<String, Object> changesAsJson(Map<String, AuditEntry.Change> changes) {
        Map<String, Object> result = new TreeMap<>();
        changes.forEach((field, change) -> {
            Map<String, Object> sides = new TreeMap<>();
            sides.put("before", plain(change.before()));
            sides.put("after", plain(change.after()));
            result.put(field, sides);
        });
        return result;
    }

    /** Enums as their names, collections as sorted lists (stable to read and compare). */
    private static Object plain(Object value) {
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(AuditLog::plain).map(String::valueOf).sorted().collect(Collectors.toList());
        }
        return value;
    }

    private String toJson(Map<String, ?> value) {
        Map<String, Object> sorted = new TreeMap<>();
        value.forEach((key, item) -> sorted.put(key, plain(item)));
        return json.writeValueAsString(sorted);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fromJson(String value) {
        return value == null ? Map.of() : json.readValue(value, Map.class);
    }

    /** Time-ordered ids like every other table (UUID version 7). */
    static UUID uuidV7(Instant at) {
        long millis = at.toEpochMilli();
        long mostSignificant = (millis << 16) | 0x7000L | (RANDOM.nextInt() & 0x0FFFL);
        long leastSignificant = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(mostSignificant, leastSignificant);
    }

    private static final class Query {

        private final StringBuilder sql = new StringBuilder();
        private final List<Object> arguments = new ArrayList<>();

        void add(String condition, Object argument) {
            sql.append(sql.isEmpty() ? "where " : " and ").append(condition);
            arguments.add(argument);
        }

        void addIf(String condition, Object argument) {
            if (argument != null) {
                add(condition, argument);
            }
        }
    }
}
