package com.workix.shared.tenant;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A job's work runs once per organization, each in its own scope, and one failure does not stop the others. */
class OrganizationJobsTest {

    static final UUID ORG_A = UUID.fromString("0195f3a0-0000-7000-8000-00000000000a");
    static final UUID ORG_B = UUID.fromString("0195f3a0-0000-7000-8000-00000000000b");
    static final UUID ORG_C = UUID.fromString("0195f3a0-0000-7000-8000-00000000000c");

    @AfterEach
    void noScopeLeftBehind() {
        assertThat(TenantContext.isActive()).isFalse();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void eachOrganizationRunsInItsOwnScope() {
        List<String> seen = new ArrayList<>();

        OrganizationJobs.Outcome outcome = OrganizationJobs.forEach("test-job", List.of(ORG_A, ORG_B),
                organizationId -> seen.add(organizationId + "=" + TenantContext.currentOrganization().orElseThrow()));

        assertThat(seen).containsExactly(ORG_A + "=" + ORG_A, ORG_B + "=" + ORG_B);
        assertThat(outcome).isEqualTo(new OrganizationJobs.Outcome("test-job", 2, List.of()));
        assertThat(outcome.allSucceeded()).isTrue();
    }

    @Test
    void aFailingOrganizationDoesNotStopTheOthers() {
        List<UUID> processed = new ArrayList<>();

        OrganizationJobs.Outcome outcome = OrganizationJobs.forEach("test-job", List.of(ORG_A, ORG_B, ORG_C),
                organizationId -> {
                    if (organizationId.equals(ORG_B)) {
                        throw new IllegalStateException("broken data in B");
                    }
                    processed.add(organizationId);
                });

        assertThat(processed).containsExactly(ORG_A, ORG_C);
        assertThat(outcome.succeeded()).isEqualTo(2);
        assertThat(outcome.failed()).containsExactly(ORG_B);
        assertThat(outcome.allSucceeded()).isFalse();
    }

    @Test
    void failuresAreCountedAsAMetric() {
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        Metrics.addRegistry(metrics);
        try {
            OrganizationJobs.forEach("test-job", List.of(ORG_A, ORG_B), organizationId -> {
                if (organizationId.equals(ORG_B)) {
                    throw new IllegalStateException("broken data in B");
                }
            });

            assertThat(metrics.counter(OrganizationJobs.FAILURES_METRIC, "job", "test-job").count()).isEqualTo(1);
        } finally {
            Metrics.removeRegistry(metrics);
        }
    }

    @Test
    void invalidOrganizationIdsAreReportedAsFailures() {
        OrganizationJobs.Outcome outcome = OrganizationJobs.forEach("test-job",
                List.of(ORG_A, TenantContext.NO_ORGANIZATION), organizationId -> {
                });

        assertThat(outcome.succeeded()).isOne();
        assertThat(outcome.failed()).containsExactly(TenantContext.NO_ORGANIZATION);
    }

    @Test
    void mustStartOutsideAnyOrganizationScope() {
        TenantContext.runAs(ORG_A, () -> assertThatThrownBy(() -> OrganizationJobs.forEach("test-job",
                List.of(ORG_A), organizationId -> {
                })).isInstanceOf(IllegalStateException.class).hasMessageContaining("outside any organization scope"));
    }

    @Test
    void mustStartOutsideATransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        List<UUID> processed = new ArrayList<>();

        OrganizationJobs.Outcome outcome = OrganizationJobs.forEach("test-job", List.of(ORG_A), processed::add);

        assertThat(processed).as("the scope cannot start inside a transaction").isEmpty();
        assertThat(outcome.failed()).containsExactly(ORG_A);
    }
}
