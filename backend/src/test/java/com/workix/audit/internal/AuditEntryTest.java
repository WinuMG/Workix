package com.workix.audit.internal;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Only real changes are recorded, and ids are time-ordered like every other table's (US-14.1). */
class AuditEntryTest {

    @Test
    void keepsOnlyFieldsThatChanged() {
        AuditEntry entry = AuditEntry.of(UUID.randomUUID(), UUID.randomUUID(), "USER", UUID.randomUUID(), "UPDATED")
                .change("name", "Sam", "Sam")
                .change("active", true, false)
                .change("roles", Set.of("A", "B"), List.of("B", "A"))
                .change("email", null, "sam@example.com")
                .detail("reason", null)
                .detail("by", "admin")
                .build();

        assertThat(entry.changes()).containsOnlyKeys("active", "email");
        assertThat(entry.changes().get("active")).isEqualTo(new AuditEntry.Change(true, false));
        assertThat(entry.details()).containsOnlyKeys("by");
    }

    @Test
    void idsAreVersion7AndSortByTime() {
        UUID earlier = AuditLog.uuidV7(Instant.parse("2026-11-20T08:00:00Z"));
        UUID later = AuditLog.uuidV7(Instant.parse("2026-11-20T08:00:01Z"));

        assertThat(earlier.version()).isEqualTo(7);
        assertThat(earlier.variant()).isEqualTo(2);
        assertThat(earlier.toString()).isLessThan(later.toString());
    }
}
