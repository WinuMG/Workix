package com.workix.priority.internal;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The daily urgency check of US-07.1 (sub-task 07.1.4): as days pass, orders come within 7 and 2 days of their due
 * date or become overdue, and their urgency rises. Organizations are in different time zones, so their day starts at
 * different hours: the job runs every hour and each organization's orders change once, on the first run after its
 * local midnight. Later runs that day find nothing changed and store nothing.
 */
@Component
class PriorityRecalculationJob {

    static final String LOCK_NAME = "priority-due-date-recalculation";

    private final OrganizationDirectory organizations;
    private final PriorityRecalculationService recalculation;

    PriorityRecalculationJob(OrganizationDirectory organizations, PriorityRecalculationService recalculation) {
        this.organizations = organizations;
        this.recalculation = recalculation;
    }

    @Scheduled(cron = "${workix.priority.recalculation.cron:0 5 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void recalculateApproachingDueDates() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(),
                organizationId -> recalculation.dueDatesApproached());
    }
}
