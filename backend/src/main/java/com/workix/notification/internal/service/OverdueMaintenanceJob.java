package com.workix.notification.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.OrganizationJobs;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Looks for preventive maintenance that became overdue (US-11.1). It runs every hour because each organization's day
 * starts at its own midnight; an order that was already announced is not announced again.
 */
@Component
class OverdueMaintenanceJob {

    static final String LOCK_NAME = "overdue-maintenance-notifications";

    private final OrganizationDirectory organizations;
    private final NotificationRules rules;

    OverdueMaintenanceJob(OrganizationDirectory organizations, NotificationRules rules) {
        this.organizations = organizations;
        this.rules = rules;
    }

    @Scheduled(cron = "${workix.notification.overdue-maintenance.cron:0 15 * * * *}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void notifyOverdueMaintenance() {
        OrganizationJobs.forEach(LOCK_NAME, organizations.organizationIds(),
                organizationId -> rules.maintenanceOverdue());
    }
}
