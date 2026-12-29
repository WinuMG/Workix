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
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /**
     * Filters of the audit log; {@code null} means "any".
     *
     * @param item what people call the record, for example {@code WO-000012} or part of an asset code
     * @param to   exclusive
     */
    record Filter(String entityType, UUID entityId, String item, UUID actorId, String action, Instant from,
            Instant to) {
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
        query.arguments.add(requireOrganization());
        // Finds the page in the index first, so a page far back does not read every entry before it.
        return jdbc.query("select entry.* from (select id from audit_log " + query.sql
                        + " order by created_at desc, id desc limit ? offset ?) page"
                        + " join audit_log entry on entry.organization_id = ? and entry.id = page.id"
                        + " order by entry.created_at desc, entry.id desc",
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

    /** What to call the records of these entries, by their id; records without a name are left out. */
    @Transactional(readOnly = true)
    public Map<UUID, String> itemLabels(Collection<StoredEntry> entries) {
        String[] types = entries.stream().map(StoredEntry::entityType)
                .filter(AuditItem.NAMING_DETAIL::containsKey).distinct().toArray(String[]::new);
        if (types.length == 0) {
            return Map.of();
        }
        String[] ids = entries.stream().map(entry -> entry.entityId().toString()).distinct().toArray(String[]::new);
        Map<UUID, String> labels = new HashMap<>();
        // The latest entry that names the record: a schedule's title can change.
        jdbc.query("""
                        select distinct on (entity_type, entity_id) entity_type, entity_id, details from audit_log
                        where organization_id = ? and entity_type = any(?) and entity_id = any(?::uuid[])
                          and jsonb_exists_any(details, ?)
                        order by entity_type, entity_id, created_at desc, id desc""",
                row -> {
                    String label = AuditItem.label(row.getString("entity_type"), fromJson(row.getString("details")));
                    if (label != null) {
                        labels.put(row.getObject("entity_id", UUID.class), label);
                    }
                }, requireOrganization(), types, ids,
                AuditItem.NAMING_DETAIL.values().stream().distinct().toArray(String[]::new));
        return labels;
    }

    /** Every user who is the actor of an entry. */
    @Transactional(readOnly = true)
    public Set<UUID> actorIds() {
        return Set.copyOf(jdbc.queryForList("""
                select distinct actor_id from audit_log where organization_id = ? and actor_id is not null""",
                UUID.class, requireOrganization()));
    }

    /**
     * Only some entries of a record name it, so the search finds the record first and then takes all its entries.
     * A number finds the record with exactly that number; other text is looked for in asset codes, roles and titles.
     */
    private void addItem(Query query, String item) {
        AuditItem.Search search = AuditItem.Search.of(item);
        String named = "(entity_type, entity_id) in (select named.entity_type, named.entity_id from audit_log named"
                + " where named.organization_id = ? and ";
        if (search.entityType() != null) {
            query.add(named + "named.entity_type = ? and named.details ->> 'number' = ?)", requireOrganization(),
                    search.entityType(), search.number());
        } else {
            query.add(named + "(named.details ->> 'number' = ? and named.entity_type = any(?)"
                    + " or named.entity_type = 'EQUIPMENT' and named.details ->> 'assetCode' ilike ?"
                    + " or named.entity_type = 'ROLE' and named.details ->> 'roleCode' ilike ?"
                    + " or named.entity_type = 'MAINTENANCE_SCHEDULE' and named.details ->> 'title' ilike ?))",
                    requireOrganization(), search.number(),
                    new String[] {"WORK_ORDER", "FAILURE_REPORT", "INVESTIGATION"}, search.pattern(),
                    search.pattern(), search.pattern());
        }
    }

    private Query where(Filter filter) {
        Query query = new Query();
        query.add("organization_id = ?", requireOrganization());
        query.addIf("entity_type = ?", filter.entityType());
        query.addIf("entity_id = ?", filter.entityId());
        if (filter.item() != null) {
            addItem(query, filter.item());
        }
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

        void add(String condition, Object... values) {
            sql.append(sql.isEmpty() ? "where " : " and ").append(condition);
            arguments.addAll(Arrays.asList(values));
        }

        void addIf(String condition, Object argument) {
            if (argument != null) {
                add(condition, argument);
            }
        }
    }
}
