package com.workix.notification.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends the daily email about overdue maintenance (US-11.3). It runs every hour because 07:00 comes at a different
 * hour in each organization's time zone; {@link OverdueDigest} sends it once a day.
 */
@Component
class OverdueDigestJob {

    static final String LOCK_NAME = "overdue-maintenance-digest";

    private final OrganizationDirectory organizations;
    private final OverdueDigest digest;

    OverdueDigestJob(OrganizationDirectory organizations, OverdueDigest digest) {
        this.organizations = organizations;
        this.digest = digest;
    }

    @Scheduled(cron = "${workix.notification.overdue-digest.cron:0 2 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void sendDigests() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(), organizationId -> digest.send());
    }
}
