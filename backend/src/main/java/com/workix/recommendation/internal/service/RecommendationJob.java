package com.workix.recommendation.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The nightly recommendation job of US-13.1 (sub-task 13.1.2). Organizations are in different time zones, so it runs
 * every hour and each organization gets its run in its own night. The lock keeps two instances from running it at once.
 */
@Component
class RecommendationJob {

    static final String LOCK_NAME = "recommendations";

    private final OrganizationDirectory organizations;
    private final NightlyRecommendations nightly;

    RecommendationJob(OrganizationDirectory organizations, NightlyRecommendations nightly) {
        this.organizations = organizations;
        this.nightly = nightly;
    }

    @Scheduled(cron = "${workix.recommendation.nightly.cron:0 30 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT50M", lockAtLeastFor = "PT30S")
    public void runRules() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(), organizationId -> nightly.runIfDue());
    }
}
