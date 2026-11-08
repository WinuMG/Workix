package testfixtures.persistence;

import com.workix.TestcontainersConfiguration;
import com.workix.shared.error.StaleVersionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies BaseEntity / VersionedEntity against real PostgreSQL: UUIDv7 ids, UTC timestamps from the
 * application clock, optimistic locking, and that the mappings pass Hibernate schema validation.
 */
@SpringBootTest(
        classes = PersistenceFixtureApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.flyway.locations=classpath:db/migration,classpath:db/testfixtures")
@Import(TestcontainersConfiguration.class)
class BaseEntityPersistenceIT {

    static final Instant T0 = Instant.parse("2026-03-01T08:30:00.123456Z");
    static final Instant T1 = Instant.parse("2026-03-02T17:45:00Z");

    @Autowired
    SampleRecordRepository records;

    @Autowired
    SampleEventRepository events;

    @Autowired
    MutableClock clock;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void resetClock() {
        clock.set(T0);
    }

    @Test
    void insertAssignsUuidV7IdTimestampsAndInitialVersion() {
        SampleRecord record = new SampleRecord("Hydraulic press");
        assertThat(record.getId()).isNull();

        SampleRecord saved = records.save(record);

        assertThat(saved).as("new entities are persisted, not merged into a copy").isSameAs(record);
        assertThat(saved.getId().version()).isEqualTo(7);
        assertThat(saved.getId().variant()).isEqualTo(2);
        assertThat(saved.getCreatedAt()).isEqualTo(T0);
        assertThat(saved.getUpdatedAt()).isEqualTo(T0);
        assertThat(saved.getVersion()).isZero();
    }

    @Test
    void timestampsAreStoredAsUtcInstants() {
        SampleRecord saved = records.save(new SampleRecord("Conveyor"));

        // Read the instant back in a non-UTC session time zone: timestamptz must still hold exactly T0.
        Double epochSeconds = tx.execute(status -> {
            jdbc.execute("SET LOCAL TIME ZONE 'Asia/Colombo'");
            return jdbc.queryForObject(
                    "select extract(epoch from created_at)::float8 from test_sample_record where id = ?",
                    Double.class, saved.getId());
        });

        assertThat(epochSeconds).isEqualTo(T0.getEpochSecond() + T0.getNano() / 1e9);
    }

    @Test
    void idsAreTimeOrdered() throws InterruptedException {
        UUID first = records.save(new SampleRecord("A")).getId();
        Thread.sleep(2);
        UUID second = records.save(new SampleRecord("B")).getId();

        long firstMillis = first.getMostSignificantBits() >>> 16;
        long secondMillis = second.getMostSignificantBits() >>> 16;
        assertThat(secondMillis).isGreaterThan(firstMillis);
        assertThat(second).isGreaterThan(first);
    }

    @Test
    void updateIncrementsVersionAndRefreshesUpdatedAtOnly() {
        UUID id = records.save(new SampleRecord("Pump")).getId();
        clock.set(T1);

        tx.executeWithoutResult(status -> records.findById(id).orElseThrow().rename("Pump P-101"));

        SampleRecord reloaded = records.findById(id).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Pump P-101");
        assertThat(reloaded.getVersion()).isEqualTo(1);
        assertThat(reloaded.getCreatedAt()).isEqualTo(T0);
        assertThat(reloaded.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void concurrentUpdateOfStaleCopyIsRejected() {
        UUID id = records.save(new SampleRecord("Mixer")).getId();
        SampleRecord copyA = records.findById(id).orElseThrow();
        SampleRecord copyB = records.findById(id).orElseThrow();

        copyA.rename("Mixer M-1");
        records.save(copyA);

        copyB.rename("Mixer M-2");
        assertThatThrownBy(() -> records.save(copyB)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(records.findById(id).orElseThrow().getName()).isEqualTo("Mixer M-1");
    }

    @Test
    void checkVersionRejectsEditsBasedOnAnOlderVersion() {
        SampleRecord saved = records.save(new SampleRecord("Boiler"));

        assertThatCode(() -> saved.checkVersion(0)).doesNotThrowAnyException();
        assertThatThrownBy(() -> saved.checkVersion(3))
                .isInstanceOf(StaleVersionException.class)
                .hasMessageContaining(saved.getId().toString());
    }

    @Test
    void appendOnlyRecordGetsIdAndCreatedAt() {
        SampleEvent saved = events.save(new SampleEvent("Reading recorded"));

        assertThat(saved.getId().version()).isEqualTo(7);
        assertThat(saved.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void equalityIsBasedOnId() {
        UUID id = records.save(new SampleRecord("Lathe")).getId();

        SampleRecord first = records.findById(id).orElseThrow();
        SampleRecord second = records.findById(id).orElseThrow();
        assertThat(first).isNotSameAs(second).isEqualTo(second).hasSameHashCodeAs(second);

        assertThat(new SampleRecord("X")).isNotEqualTo(new SampleRecord("X"));
    }
}
