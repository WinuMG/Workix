-- Preventive maintenance schedules (US-08.1, FR-03): recurring work on one piece of equipment every n days, weeks or
-- months, with a checklist that is copied into each work order. The daily job (US-08.2) creates the work order
-- lead_time_days before next_due_date; closing it calculates the next due date (FLOATING: completion + interval;
-- FIXED: previous due date + interval). One unfinished order per schedule is enforced on work_order by
-- uk_work_order_open_per_schedule (V10).
CREATE TABLE maintenance_schedule (
    id                       uuid          PRIMARY KEY,
    created_at               timestamptz   NOT NULL,
    updated_at               timestamptz   NOT NULL,
    version                  bigint        NOT NULL DEFAULT 0,
    organization_id          uuid          NOT NULL,
    equipment_id             uuid          NOT NULL REFERENCES equipment (id),
    title                    varchar(200)  NOT NULL,
    maintenance_instructions varchar(4000),
    interval_value           integer       NOT NULL,
    interval_unit            varchar(10)   NOT NULL,
    due_basis                varchar(10)   NOT NULL DEFAULT 'FLOATING',
    next_due_date            date          NOT NULL,
    -- When the work of the last cycle was completed; empty until the first cycle is done.
    last_completed_on        date,
    lead_time_days           integer       NOT NULL,
    grace_period_days        integer       NOT NULL,
    -- Preventive orders are scored with impact 4 instead of 2 when the line must be shut down (US-08.2).
    needs_line_shutdown      boolean       NOT NULL DEFAULT false,
    active                   boolean       NOT NULL DEFAULT true,
    -- The work order of the current cycle: set when it is created, cleared when it is closed. No foreign key: the
    -- work order module owns its orders and announces their closing (MaintenanceCompleted).
    current_work_order_id    uuid,
    created_by               uuid          REFERENCES app_user (id),
    CONSTRAINT ck_maintenance_schedule_interval_value CHECK (interval_value BETWEEN 1 AND 999),
    CONSTRAINT ck_maintenance_schedule_interval_unit CHECK (interval_unit IN ('DAYS', 'WEEKS', 'MONTHS')),
    CONSTRAINT ck_maintenance_schedule_due_basis CHECK (due_basis IN ('FLOATING', 'FIXED')),
    CONSTRAINT ck_maintenance_schedule_lead_time CHECK (lead_time_days BETWEEN 0 AND 365),
    CONSTRAINT ck_maintenance_schedule_grace_period CHECK (grace_period_days BETWEEN 0 AND 365)
);

CREATE INDEX ix_maintenance_schedule_organization_due
    ON maintenance_schedule (organization_id, active, next_due_date);
CREATE INDEX ix_maintenance_schedule_organization_equipment ON maintenance_schedule (organization_id, equipment_id);
CREATE INDEX ix_maintenance_schedule_organization_work_order
    ON maintenance_schedule (organization_id, current_work_order_id);

-- The checklist template of a schedule, in order.
CREATE TABLE maintenance_schedule_task (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    schedule_id     uuid         NOT NULL REFERENCES maintenance_schedule (id),
    position        integer      NOT NULL,
    description     varchar(500) NOT NULL,
    CONSTRAINT ck_maintenance_schedule_task_position CHECK (position >= 0)
);

CREATE INDEX ix_maintenance_schedule_task_organization_schedule
    ON maintenance_schedule_task (organization_id, schedule_id, position);
