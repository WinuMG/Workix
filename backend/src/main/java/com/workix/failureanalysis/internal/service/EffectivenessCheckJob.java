package com.workix.failureanalysis.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The scheduled effectiveness check of US-10.6 (sub-task 10.6.1). It runs every hour because each organization's day
 * starts at its own midnight, and so that a recurrence reopens its investigation within the hour once the check has
 * started. A run that finds nothing new stores nothing.
 */
@Component
class EffectivenessCheckJob {

    static final String LOCK_NAME = "investigation-effectiveness";

    private final OrganizationDirectory organizations;
    private final EffectivenessService effectiveness;

    EffectivenessCheckJob(OrganizationDirectory organizations, EffectivenessService effectiveness) {
        this.organizations = organizations;
        this.effectiveness = effectiveness;
    }

    @Scheduled(cron = "${workix.failure-analysis.effectiveness-check.cron:0 20 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void checkCompletedInvestigations() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(),
                organizationId -> effectiveness.checkDue());
    }
}
