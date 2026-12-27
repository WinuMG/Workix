package com.workix.recommendation.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The job of US-13.4 (sub-task 13.4.1). It runs every hour because each organization's day starts at its own midnight;
 * a recommendation that was measured is not looked at again.
 */
@Component
class EffectivenessReviewJob {

    static final String LOCK_NAME = "recommendation-effectiveness";

    private final OrganizationDirectory organizations;
    private final EffectivenessReviews reviews;

    EffectivenessReviewJob(OrganizationDirectory organizations, EffectivenessReviews reviews) {
        this.organizations = organizations;
        this.reviews = reviews;
    }

    @Scheduled(cron = "${workix.recommendation.effectiveness.cron:0 45 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT30S")
    public void measureCompletedRecommendations() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(), organizationId -> reviews.measureDue());
    }
}
