package testfixtures.events;

import com.workix.TestcontainersConfiguration;
import com.workix.shared.internal.events.EventRetryJob;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.modulith.events.core.EventSerializer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Module events survive a restart (specification 8.3, NFR-03, sub-task 01.3.4). The application is started and
 * stopped like a real deployment, against one PostgreSQL database that outlives every application context:
 * <ul>
 *   <li>An event is stored in the same transaction as the business change, and disappears with it on rollback.</li>
 *   <li>An event whose listener failed, or whose delivery was cut short by a crash, is delivered after a restart,
 *       exactly once, in the event's organization.</li>
 *   <li>A delivery that may still be running on another instance (younger than {@code min-age}) is left alone.</li>
 *   <li>The retry job gives up after {@code max-attempts} and deletes completed events after {@code retention}.</li>
 * </ul>
 */
class EventDeliveryAcrossRestartsIT {

    static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");

    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE);
    static JdbcTemplate jdbc;

    final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    final UUID orgA = UUID.randomUUID();

    @BeforeAll
    static void startDatabase() {
        DATABASE.start();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(),
                DATABASE.getPassword()));
    }

    @AfterAll
    static void stopDatabase() {
        DATABASE.stop();
    }

    @BeforeEach
    void resetListener() {
        NoteListener.reset();
    }

    @AfterEach
    void stopApplicationsAndClearData() {
        contexts.forEach(ConfigurableApplicationContext::close);
        NoteListener.reset();
        jdbc.execute("truncate event_publication, test_tenant_note, shedlock");
    }

    @Test
    void eventIsStoredWithTheBusinessChangeAndDelivered() {
        ConfigurableApplicationContext app = start(T0);

        NoteRecorded event = TenantContext.callAs(orgA, () -> app.getBean(NoteService.class).record("press inspected"));

        await().atMost(Duration.ofSeconds(10)).until(() -> isCompleted(event));
        assertThat(NoteListener.deliveries).singleElement()
                .satisfies(delivery -> assertThat(delivery.eventId()).isEqualTo(event.eventId()));
    }

    @Test
    void rollbackDiscardsTheBusinessChangeAndTheEvent() {
        ConfigurableApplicationContext app = start(T0);

        assertThatThrownBy(() -> TenantContext.runAs(orgA, () -> app.getBean(NoteService.class).recordThenFail("x")))
                .hasMessage("business rule broken after publishing");

        assertThat(jdbc.queryForObject("select count(*) from event_publication", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from test_tenant_note", Integer.class)).isZero();
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                .until(() -> NoteListener.deliveries.isEmpty());
    }

    @Test
    void failedEventIsDeliveredOnceAfterRestartInItsOrganization() {
        UUID orgB = UUID.randomUUID();
        jdbc.update("insert into test_tenant_note (id, created_at, organization_id, message) "
                + "values (gen_random_uuid(), now(), ?, 'note of another organization')", orgB);
        NoteListener.failing = true;
        ConfigurableApplicationContext first = start(T0);
        NoteRecorded event = TenantContext.callAs(orgA, () -> first.getBean(NoteService.class).record("pump checked"));
        await().atMost(Duration.ofSeconds(10)).until(() -> "FAILED".equals(publication(event).get("status")));
        stop(first);
        assertThat(publication(event).get("completion_date")).as("still undelivered after shutdown").isNull();

        NoteListener.reset();
        ConfigurableApplicationContext second = start(T0.plus(Duration.ofHours(1)));

        await().atMost(Duration.ofSeconds(10)).until(() -> isCompleted(event));
        assertThat(NoteListener.deliveries).singleElement().satisfies(delivery -> {
            assertThat(delivery.eventId()).isEqualTo(event.eventId());
            assertThat(delivery.scopeOrganization()).as("listener runs in the event's organization").isEqualTo(orgA);
            assertThat(delivery.noteVisible()).isTrue();
            assertThat(delivery.visibleNotes()).as("only organization A's notes are visible").isEqualTo(1);
        });

        second.getBean(EventRetryJob.class).resendIncompleteEvents();
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                .until(() -> NoteListener.deliveries.size() == 1);
    }

    /** The application died while the event was waiting, being delivered, or being re-sent. */
    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "PROCESSING", "RESUBMITTED"})
    void deliveryCutShortByACrashIsResentAfterRestart(String statusAtCrash) {
        NoteRecorded event = failedEvent();
        jdbc.update("update event_publication set status = ? where listener_id like '%NoteListener%'", statusAtCrash);

        start(T0.plus(Duration.ofHours(1)));

        await().atMost(Duration.ofSeconds(10)).until(() -> isCompleted(event));
        assertThat(NoteListener.deliveries).hasSize(1);
    }

    /** With several instances, a young incomplete event may still be in delivery elsewhere: it is not sent again. */
    @Test
    void eventYoungerThanMinAgeIsNotResent() {
        NoteRecorded event = failedEvent();
        jdbc.update("update event_publication set status = 'PROCESSING'");

        ConfigurableApplicationContext app = start(T0.plus(Duration.ofMinutes(1)));
        app.getBean(EventRetryJob.class).resendIncompleteEvents();

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> NoteListener.deliveries.isEmpty());
        assertThat(publication(event).get("status")).isEqualTo("PROCESSING");
    }

    @Test
    void retryJobGivesUpAfterMaxAttempts() {
        NoteListener.failing = true;
        ConfigurableApplicationContext app = start(T0, "--workix.events.retry.max-attempts=2");
        MutableClock clock = app.getBean(MutableClock.class);
        EventRetryJob job = app.getBean(EventRetryJob.class);
        NoteRecorded event = TenantContext.callAs(orgA, () -> app.getBean(NoteService.class).record("valve"));
        await().atMost(Duration.ofSeconds(10)).until(() -> "FAILED".equals(publication(event).get("status")));

        clock.advance(Duration.ofHours(1));
        job.resendIncompleteEvents();
        await().atMost(Duration.ofSeconds(10)).until(() -> NoteListener.deliveries.size() == 2
                && "FAILED".equals(publication(event).get("status")));

        clock.advance(Duration.ofHours(1));
        job.resendIncompleteEvents();

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> NoteListener.deliveries.size() == 2);
        assertThat(publication(event)).containsEntry("status", "FAILED").containsEntry("completion_attempts", 2);
    }

    @Test
    void retryJobDeletesCompletedEventsAfterTheRetention() {
        ConfigurableApplicationContext app = start(T0, "--workix.events.retry.retention=1h");
        NoteRecorded event = TenantContext.callAs(orgA, () -> app.getBean(NoteService.class).record("belt"));
        await().atMost(Duration.ofSeconds(10)).until(() -> isCompleted(event));

        app.getBean(EventRetryJob.class).resendIncompleteEvents();
        assertThat(jdbc.queryForObject("select count(*) from event_publication", Integer.class)).isOne();

        app.getBean(MutableClock.class).advance(Duration.ofHours(2));
        app.getBean(EventRetryJob.class).resendIncompleteEvents();
        assertThat(jdbc.queryForObject("select count(*) from event_publication", Integer.class)).isZero();
    }

    @Test
    void eventsRoundTripThroughTheRegistrySerializer() {
        EventSerializer serializer = start(T0).getBean(EventSerializer.class);
        NoteRecorded event = new NoteRecorded(UUID.randomUUID(), orgA, UUID.randomUUID());

        Object stored = serializer.serialize(event);

        assertThat(serializer.deserialize(stored, NoteRecorded.class)).isEqualTo(event);
    }

    /** An event whose first delivery failed in an application that has since stopped. */
    private NoteRecorded failedEvent() {
        NoteListener.failing = true;
        ConfigurableApplicationContext first = start(T0);
        NoteRecorded event = TenantContext.callAs(orgA, () -> first.getBean(NoteService.class).record("motor"));
        await().atMost(Duration.ofSeconds(10)).until(() -> "FAILED".equals(publication(event).get("status")));
        stop(first);
        NoteListener.reset();
        return event;
    }

    private ConfigurableApplicationContext start(Instant now, String... arguments) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.datasource.url=" + DATABASE.getJdbcUrl(),
                "--spring.datasource.username=" + DATABASE.getUsername(),
                "--spring.datasource.password=" + DATABASE.getPassword(),
                "--fixture.clock=" + now,
                // One test plays several instances in a row; the default (30s) would make the next one skip its run.
                "--workix.events.retry.lock-at-least-for=PT0S"));
        args.addAll(List.of(arguments));
        ConfigurableApplicationContext context = new SpringApplicationBuilder(EventsFixtureApplication.class)
                .web(WebApplicationType.NONE)
                .run(args.toArray(String[]::new));
        contexts.add(context);
        return context;
    }

    private void stop(ConfigurableApplicationContext context) {
        context.close();
        contexts.remove(context);
    }

    private boolean isCompleted(NoteRecorded event) {
        Map<String, Object> row = publication(event);
        return row.get("completion_date") != null && "COMPLETED".equals(row.get("status"));
    }

    private static Map<String, Object> publication(NoteRecorded event) {
        return jdbc.queryForMap("select status, completion_date, completion_attempts from event_publication "
                + "where serialized_event like ?", "%" + event.eventId() + "%");
    }
}
