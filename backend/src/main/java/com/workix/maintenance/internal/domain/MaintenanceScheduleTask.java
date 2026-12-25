package com.workix.maintenance.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;

/** One line of a schedule's checklist template, copied into every work order of the schedule (FR-03). */
@Entity
@Table(name = "maintenance_schedule_task")
public class MaintenanceScheduleTask extends OrganizationOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "schedule_id", nullable = false, updatable = false)
    private MaintenanceSchedule schedule;

    @Column(name = "position", nullable = false)
    private int position;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    protected MaintenanceScheduleTask() {
    }

    MaintenanceScheduleTask(MaintenanceSchedule schedule, int position, String description) {
        this.schedule = Objects.requireNonNull(schedule, "schedule");
        this.position = position;
        this.description = Objects.requireNonNull(description, "description");
    }

    public int getPosition() {
        return position;
    }

    public String getDescription() {
        return description;
    }
}
