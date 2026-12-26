package com.workix.analytics.internal.reports;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every hour: deletes report files that expired and gives up on exports that were never finished (US-12.4). */
@Component
class ReportExportCleanupJob {

    static final String LOCK_NAME = "report-export-cleanup";

    private final OrganizationDirectory organizations;
    private final ReportExporter exporter;

    ReportExportCleanupJob(OrganizationDirectory organizations, ReportExporter exporter) {
        this.organizations = organizations;
        this.exporter = exporter;
    }

    @Scheduled(cron = "${workix.reports.cleanup.cron:0 40 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void cleanUp() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(), exporter::cleanUp);
    }
}
