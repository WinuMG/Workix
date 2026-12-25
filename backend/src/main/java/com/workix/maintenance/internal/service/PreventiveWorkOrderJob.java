package com.workix.maintenance.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The daily preventive work order job of US-08.2 (sub-task 08.2.1). Organizations are in different time zones, so it
 * runs every hour and each organization gets its orders on the first run at or after 01:00 its local time; later runs
 * find every due schedule with its order and create nothing. The lock keeps two instances from running it at once.
 */
@Component
class PreventiveWorkOrderJob {

    static final String LOCK_NAME = "preventive-work-orders";

    private final OrganizationDirectory organizations;
    private final PreventiveWorkOrderService preventive;

    PreventiveWorkOrderJob(OrganizationDirectory organizations, PreventiveWorkOrderService preventive) {
        this.organizations = organizations;
        this.preventive = preventive;
    }

    @Scheduled(cron = "${workix.maintenance.preventive.cron:0 0 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void createDueWorkOrders() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(),
                organizationId -> preventive.createDueWorkOrders());
    }
}
