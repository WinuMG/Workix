package com.workix.shared.tenant;

import io.micrometer.core.instrument.Metrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Runs one scheduled job's work for every organization, each inside its own organization scope (specification 8.4,
 * NFR-05). A job thread has no access token, so without this it sees no organization's data at all.
 * <pre>{@code
 * @Scheduled(cron = "${workix.maintenance.due-check.cron}")
 * @SchedulerLock(name = "preventive-work-orders", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
 * public void createDuePreventiveWorkOrders() {            // not @Transactional
 *     OrganizationJobs.forEach("preventive-work-orders", organizations.organizationIds(),
 *             organizationId -> plans.createDueWorkOrders()); // @Transactional service method
 * }
 * }</pre>
 * One organization's failure is logged and does not stop the others; the next run tries it again. The work for an
 * organization runs in its own scope and must open its own transaction (call a {@code @Transactional} service), so
 * {@code forEach} itself must be called outside any transaction and outside any organization scope.
 */
public final class OrganizationJobs {

    private static final Logger log = LoggerFactory.getLogger(OrganizationJobs.class);

    /** Counts failed organizations per job: the job itself ends normally, so its own metric does not show them. */
    static final String FAILURES_METRIC = "workix.job.organization.failures";

    private OrganizationJobs() {
    }

    /**
     * What one run did.
     *
     * @param failed organizations whose work threw an exception
     */
    public record Outcome(String jobName, int succeeded, List<UUID> failed) {

        public Outcome {
            failed = List.copyOf(failed);
        }

        public boolean allSucceeded() {
            return failed.isEmpty();
        }
    }

    /**
     * Runs {@code work} once per organization, inside {@link TenantContext#runAs} for that organization.
     *
     * @param jobName       the job's lock name, used in log messages
     * @param organizations the organizations to process, usually {@code OrganizationDirectory.organizationIds()}
     * @param work          receives the organization id; runs in that organization's scope
     * @throws IllegalStateException when called inside an organization scope or a transaction
     */
    public static Outcome forEach(String jobName, Collection<UUID> organizations, Consumer<UUID> work) {
        Objects.requireNonNull(jobName, "jobName");
        Objects.requireNonNull(work, "work");
        if (TenantContext.isActive()) {
            throw new IllegalStateException("Job " + jobName + " must start outside any organization scope.");
        }
        int succeeded = 0;
        List<UUID> failed = new ArrayList<>();
        for (UUID organizationId : List.copyOf(organizations)) {
            try {
                TenantContext.runAs(organizationId, () -> work.accept(organizationId));
                succeeded++;
            } catch (RuntimeException e) {
                failed.add(organizationId);
                Metrics.counter(FAILURES_METRIC, "job", jobName).increment();
                log.error("Job {} failed for organization {}; it is retried on the next run.", jobName,
                        organizationId, e);
            }
        }
        if (!failed.isEmpty()) {
            log.error("Job {} finished with {} organization(s) failed and {} succeeded.", jobName, failed.size(),
                    succeeded);
        } else {
            log.debug("Job {} finished for {} organization(s).", jobName, succeeded);
        }
        return new Outcome(jobName, succeeded, failed);
    }
}
