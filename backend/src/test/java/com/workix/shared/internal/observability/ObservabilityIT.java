package com.workix.shared.internal.observability;

import com.workix.TestcontainersConfiguration;
import com.workix.shared.web.RequestMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Health checks, metrics and request ids as the running application offers them (US-01.2, sub-task 01.2.3). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ObservabilityIT {

    @LocalServerPort
    private int port;
    @LocalManagementPort
    private int managementPort;
    @Autowired
    private AsyncTaskExecutor applicationTaskExecutor;
    @Autowired
    private ThreadPoolTaskSchedulerBuilder schedulers;
    @Autowired
    private JdbcClient jdbc;

    private final RestClient http = RestClient.builder().defaultStatusHandler(status -> true, (request, response) -> {
    }).build();

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void healthAnswersWithoutLoginAndWithoutDetails(String path) {
        ResponseEntity<String> response = get(managementPort, path);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"").doesNotContain("PostgreSQL", "components");
    }

    @Test
    void metricsCoverRequestsEventsEmailsAndSecurity() {
        get(port, "/api/v1/equipment");
        UUID failed = UUID.randomUUID();
        jdbc.sql("insert into event_publication (id, listener_id, event_type, serialized_event, publication_date, "
                + "status, completion_attempts) values (?, 'a', 'b', '{}', now(), 'FAILED', 12)").param(failed).update();
        try {
            assertThat(get(managementPort, "/actuator/prometheus").getBody())
                    .contains("http_server_requests_seconds_bucket")
                    .contains("workix_event_publications{state=\"failed\"} 1.0")
                    .contains("workix_event_publications{state=\"waiting\"}")
                    .contains("workix_emails_total{outcome=\"failed\"}")
                    .contains("workix_security_events_total{reason=\"none\",type=\"refresh_token_reused\"}")
                    .contains("jvm_memory_used_bytes");
        } finally {
            jdbc.sql("delete from event_publication where id = ?").param(failed).update();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/prometheus", "/actuator/env"})
    void nothingOfThisIsOnThePublicPort(String path) {
        assertThat(get(port, path).getStatusCode().value()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/heapdump", "/actuator/loggers"})
    void otherManagementEndpointsAreClosed(String path) {
        assertThat(get(managementPort, path).getStatusCode().value()).isIn(401, 404);
    }

    @Test
    void asynchronousWorkLogsTheIdOfItsRequest() throws Exception {
        MDC.put(RequestMetadata.ATTRIBUTE, "request-1");
        try {
            assertThat(applicationTaskExecutor.submit(() -> MDC.get(RequestMetadata.ATTRIBUTE))
                    .get(10, TimeUnit.SECONDS)).isEqualTo("request-1");
        } finally {
            MDC.remove(RequestMetadata.ATTRIBUTE);
        }
    }

    @Test
    void everyRunOfAScheduledJobLogsItsOwnId() throws Exception {
        BlockingQueue<String> ids = new LinkedBlockingQueue<>();
        ThreadPoolTaskScheduler scheduler = schedulers.build();
        scheduler.initialize();
        try {
            scheduler.scheduleWithFixedDelay(() -> ids.add(String.valueOf(MDC.get(RequestMetadata.ATTRIBUTE))),
                    Duration.ofMillis(10));
            String first = ids.poll(10, TimeUnit.SECONDS);
            String second = ids.poll(10, TimeUnit.SECONDS);

            assertThat(first).isNotNull().isNotEqualTo("null").isNotEqualTo(second);
            assertThat(second).isNotNull().isNotEqualTo("null");
        } finally {
            scheduler.shutdown();
        }
    }

    private ResponseEntity<String> get(int onPort, String path) {
        return http.get().uri("http://localhost:" + onPort + path).retrieve().toEntity(String.class);
    }
}
