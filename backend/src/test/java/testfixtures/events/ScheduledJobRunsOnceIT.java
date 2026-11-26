package testfixtures.events;

import com.workix.TestcontainersConfiguration;
import com.workix.shared.internal.events.EventRetryJob;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A scheduled job runs only once at a time across all instances (NFR-05, sub-tasks 01.3.2 and 01.3.4). The
 * application's own lock provider plays "server A"; a second lock provider with another name on the same database
 * plays "server B".
 */
@SpringBootTest(classes = EventsFixtureApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "workix.events.retry.lock-at-least-for=PT0S")
@Import(TestcontainersConfiguration.class)
class ScheduledJobRunsOnceIT {

    @Autowired
    CountingJob job;

    @Autowired
    EventRetryJob eventRetryJob;

    @Autowired
    NoteCountingJob noteCountingJob;

    @Autowired
    NoteService notes;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcTemplate jdbc;

    LockingTaskExecutor serverB;

    @BeforeEach
    void setUp() {
        serverB = new DefaultLockingTaskExecutor(new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(jdbc)
                        .withTableName("shedlock")
                        .usingDbTime()
                        .withLockedByValue("server-b")
                        .build()));
        job.runs().set(0);
        job.holdRunsUntil(new CountDownLatch(0));
        noteCountingJob.reset();
        NoteListener.reset();
    }

    @AfterEach
    void cleanUp() {
        NoteListener.reset();
        jdbc.execute("truncate event_publication, test_tenant_note");
        // Expire the locks rather than deleting them: ShedLock remembers which lock rows exist.
        jdbc.update("update shedlock set lock_until = timezone('utc', current_timestamp) - interval '1 second'");
    }

    @Test
    void twoServersStartingTheJobTogetherRunItOnce() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        job.holdRunsUntil(release);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService servers = Executors.newFixedThreadPool(2)) {
            Future<?> onServerA = servers.submit(() -> {
                go.await();
                job.run();
                return null;
            });
            Future<?> onServerB = servers.submit(() -> {
                go.await();
                serverB.executeWithLock((Runnable) job::body, lock(CountingJob.LOCK_NAME));
                return null;
            });

            go.countDown();
            // The server that did not get the lock returns at once, while the other is still running the job.
            await().atMost(Duration.ofSeconds(10)).until(() -> onServerA.isDone() || onServerB.isDone());
            assertThat(job.runs()).as("runs while one server holds the lock").hasValue(1);

            release.countDown();
            onServerA.get();
            onServerB.get();
        }
        assertThat(job.runs()).hasValue(1);

        job.run();
        assertThat(job.runs()).as("the lock was released after the run").hasValue(2);
    }

    @Test
    void lockOfACrashedServerBlocksUntilItExpires() {
        job.run();
        jdbc.update("update shedlock set lock_until = timezone('utc', current_timestamp) + interval '1 hour', "
                + "locked_by = 'crashed-server' where name = ?", CountingJob.LOCK_NAME);

        job.run();
        assertThat(job.runs()).as("skipped while the crashed server's lock is valid").hasValue(1);

        jdbc.update("update shedlock set lock_until = timezone('utc', current_timestamp) - interval '1 minute' "
                + "where name = ?", CountingJob.LOCK_NAME);
        job.run();
        assertThat(job.runs()).as("runs once the lock has expired").hasValue(2);
    }

    @Test
    void eventRetryJobSkipsWhileAnotherServerHoldsItsLock() throws Exception {
        NoteListener.failing = true;
        NoteRecorded event = TenantContext.callAs(UUID.randomUUID(), () -> notes.record("conveyor"));
        await().atMost(Duration.ofSeconds(10)).until(() -> "FAILED".equals(status(event)));
        NoteListener.reset();
        clock.advance(Duration.ofHours(1));

        // Server B holds the retry job's lock on its own thread (ShedLock lets the thread holding a lock re-enter it).
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch releaseB = new CountDownLatch(1);
        try (ExecutorService otherServer = Executors.newSingleThreadExecutor()) {
            Future<?> holding = otherServer.submit(() -> {
                serverB.executeWithLock((Runnable) () -> {
                    locked.countDown();
                    awaitQuietly(releaseB);
                }, lock("event-publication-retry"));
                return null;
            });
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            eventRetryJob.resendIncompleteEvents();
            await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                    .until(() -> NoteListener.deliveries.isEmpty());

            releaseB.countDown();
            holding.get();
        }

        eventRetryJob.resendIncompleteEvents();
        await().atMost(Duration.ofSeconds(10)).until(() -> "COMPLETED".equals(status(event)));
        assertThat(NoteListener.deliveries).hasSize(1);
    }

    /** The shape of the real jobs: one locked run that works through every organization in its own scope. */
    @Test
    void lockedJobWorksThroughEachOrganizationInItsOwnScope() throws Exception {
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        for (UUID organization : List.of(orgA, orgA, orgB)) {
            jdbc.update("insert into test_tenant_note (id, created_at, organization_id, message) "
                    + "values (gen_random_uuid(), now(), ?, 'note')", organization);
        }

        whileServerBHolds(NoteCountingJob.LOCK_NAME, () -> noteCountingJob.countNotes(List.of(orgA, orgB)));
        assertThat(noteCountingJob.counts()).as("skipped while server B holds the lock").isEmpty();

        noteCountingJob.countNotes(List.of(orgA, orgB));
        assertThat(noteCountingJob.counts()).containsOnly(Map.entry(orgA, 2L), Map.entry(orgB, 1L));
    }

    /** Runs {@code action} on this thread while "server B" holds {@code lockName} on another thread. */
    private void whileServerBHolds(String lockName, Runnable action) throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService otherServer = Executors.newSingleThreadExecutor()) {
            Future<?> holding = otherServer.submit(() -> {
                serverB.executeWithLock((Runnable) () -> {
                    locked.countDown();
                    awaitQuietly(release);
                }, lock(lockName));
                return null;
            });
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            try {
                action.run();
            } finally {
                release.countDown();
                holding.get();
            }
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static LockConfiguration lock(String name) {
        return new LockConfiguration(Instant.now(), name, Duration.ofMinutes(1), Duration.ZERO);
    }

    private String status(NoteRecorded event) {
        return jdbc.queryForObject("select status from event_publication where serialized_event like ?",
                String.class, "%" + event.eventId() + "%");
    }
}
