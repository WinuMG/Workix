-- Work orders (US-05.1, FR-04): work orders, their technicians, checklist, labor hours and status history.
-- Equipment and users belong to other modules; work orders only refer to them by id.
-- The lifecycle columns (started_at ... cancellation_reason), checklist results and labor hours are filled by the
-- execute, verify and cancel steps of US-05.2 and US-05.3.

CREATE TABLE work_order (
    id                       uuid          PRIMARY KEY,
    created_at               timestamptz   NOT NULL,
    updated_at               timestamptz   NOT NULL,
    version                  bigint        NOT NULL DEFAULT 0,
    organization_id          uuid          NOT NULL,
    -- Shown as WO-000042. Numbers are per organization, so they cannot come from a database sequence: the next
    -- one is taken under a per-organization lock (WorkOrderNumbers) and this constraint is the safety net.
    number                   bigint        NOT NULL,
    title                    varchar(200)  NOT NULL,
    description              varchar(2000),
    maintenance_instructions varchar(4000),
    type                     varchar(20)   NOT NULL,
    source                   varchar(20)   NOT NULL,
    -- The breakdown report or preventive schedule the order was created from (their modules come later).
    failure_report_id        uuid,
    schedule_id              uuid,
    equipment_id             uuid          NOT NULL REFERENCES equipment (id),
    status                   varchar(20)   NOT NULL DEFAULT 'OPEN',
    priority                 varchar(10)   NOT NULL,
    -- The calculated priority score (FR-07); empty until the priority engine has scored the order.
    priority_score           numeric(3,2),
    -- Sort keys for the work order list (FR-07): priority class, then score, highest first. Never NULL, because
    -- PostgreSQL sorts NULL first in descending order and unscored orders must come after scored ones.
    priority_rank            smallint      GENERATED ALWAYS AS (CASE priority WHEN 'CRITICAL' THEN 4
                                               WHEN 'HIGH' THEN 3 WHEN 'MEDIUM' THEN 2 ELSE 1 END) STORED,
    priority_score_rank      numeric(3,2)  GENERATED ALWAYS AS (coalesce(priority_score, 0)) STORED,
    due_date                 date,
    lead_technician_id       uuid          REFERENCES app_user (id),
    -- Empty when the system created the order (from a breakdown report or a schedule).
    created_by               uuid          REFERENCES app_user (id),
    estimated_minutes        integer,
    started_at               timestamptz,
    completed_at             timestamptz,
    hold_reason              varchar(30),
    verified_by              uuid          REFERENCES app_user (id),
    verified_at              timestamptz,
    closed_at                timestamptz,
    cancelled_at             timestamptz,
    cancellation_reason      varchar(500),
    CONSTRAINT uk_work_order_organization_number UNIQUE (organization_id, number),
    CONSTRAINT ck_work_order_number CHECK (number > 0),
    CONSTRAINT ck_work_order_type CHECK (type IN ('PREVENTIVE', 'CORRECTIVE')),
    CONSTRAINT ck_work_order_source CHECK (source IN ('MANUAL', 'BREAKDOWN', 'SCHEDULE')),
    CONSTRAINT ck_work_order_status CHECK (status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED',
                                                      'CLOSED', 'CANCELLED')),
    CONSTRAINT ck_work_order_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_work_order_priority_score CHECK (priority_score IS NULL OR priority_score BETWEEN 1.00 AND 5.00),
    -- A breakdown order refers to its failure report and a scheduled order to its schedule; manual ones to neither.
    CONSTRAINT ck_work_order_breakdown_source CHECK ((source = 'BREAKDOWN') = (failure_report_id IS NOT NULL)),
    CONSTRAINT ck_work_order_schedule_source CHECK ((source = 'SCHEDULE') = (schedule_id IS NOT NULL)),
    CONSTRAINT ck_work_order_breakdown_type CHECK (source <> 'BREAKDOWN' OR type = 'CORRECTIVE'),
    CONSTRAINT ck_work_order_schedule_type CHECK (source <> 'SCHEDULE' OR type = 'PREVENTIVE'),
    -- OPEN means nobody is assigned yet; from ASSIGNED on there is always a lead technician (FR-04).
    CONSTRAINT ck_work_order_open_unassigned CHECK (status <> 'OPEN' OR lead_technician_id IS NULL),
    CONSTRAINT ck_work_order_assigned_has_lead
        CHECK (status IN ('OPEN', 'CANCELLED') OR lead_technician_id IS NOT NULL),
    CONSTRAINT ck_work_order_estimated_minutes CHECK (estimated_minutes IS NULL OR estimated_minutes > 0),
    CONSTRAINT ck_work_order_hold_reason CHECK (hold_reason IS NULL OR hold_reason IN
        ('WAITING_FOR_PARTS', 'WAITING_FOR_PRODUCTION_WINDOW', 'WAITING_FOR_ACCESS', 'OTHER'))
);

-- Specification 10.3: a schedule has at most one open preventive work order.
CREATE UNIQUE INDEX uk_work_order_open_per_schedule ON work_order (organization_id, schedule_id)
    WHERE status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD');
-- A breakdown report gets one corrective work order, even when its event is delivered twice.
CREATE UNIQUE INDEX uk_work_order_failure_report ON work_order (organization_id, failure_report_id)
    WHERE failure_report_id IS NOT NULL;

-- The default list order (FR-07): priority class, then score (highest first), then due date, then creation time.
CREATE INDEX ix_work_order_organization_queue
    ON work_order (organization_id, priority_rank DESC, priority_score_rank DESC, due_date, created_at);
CREATE INDEX ix_work_order_organization_status ON work_order (organization_id, status);
CREATE INDEX ix_work_order_organization_equipment ON work_order (organization_id, equipment_id);
CREATE INDEX ix_work_order_organization_lead ON work_order (organization_id, lead_technician_id);
CREATE INDEX ix_work_order_organization_due_date ON work_order (organization_id, due_date);
CREATE INDEX ix_work_order_organization_created_at ON work_order (organization_id, created_at);

-- Who works on an order: one lead technician and optional helpers (FR-04). Rows are never deleted: taking someone
-- off the order sets released_at, so the table also tells who was on the order and when.
CREATE TABLE work_order_assignment (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    organization_id uuid        NOT NULL,
    work_order_id   uuid        NOT NULL REFERENCES work_order (id),
    technician_id   uuid        NOT NULL REFERENCES app_user (id),
    role            varchar(10) NOT NULL,
    assigned_by     uuid        REFERENCES app_user (id),
    released_at     timestamptz,
    released_by     uuid        REFERENCES app_user (id),
    CONSTRAINT ck_work_order_assignment_role CHECK (role IN ('LEAD', 'HELPER')),
    CONSTRAINT ck_work_order_assignment_released CHECK (released_at IS NULL OR released_at >= created_at),
    -- One active lead per order, and nobody on an order twice. Checked when the transaction commits: a reassignment
    -- releases the old rows and adds the new ones in one transaction, and Hibernate writes the new rows first.
    CONSTRAINT ex_work_order_assignment_active_lead
        EXCLUDE USING btree (organization_id WITH =, work_order_id WITH =)
        WHERE (role = 'LEAD' AND released_at IS NULL) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ex_work_order_assignment_active_technician
        EXCLUDE USING btree (organization_id WITH =, work_order_id WITH =, technician_id WITH =)
        WHERE (released_at IS NULL) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX ix_work_order_assignment_organization_work_order
    ON work_order_assignment (organization_id, work_order_id);
-- "Work orders assigned to this technician" (lead or helper).
CREATE INDEX ix_work_order_assignment_organization_technician
    ON work_order_assignment (organization_id, technician_id) WHERE released_at IS NULL;

-- The order's task checklist. The result columns are filled while the work is done (US-05.2).
CREATE TABLE work_order_task (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    work_order_id   uuid         NOT NULL REFERENCES work_order (id),
    position        integer      NOT NULL,
    description     varchar(500) NOT NULL,
    result          varchar(20),
    result_note     varchar(500),
    completed_by    uuid         REFERENCES app_user (id),
    completed_at    timestamptz,
    CONSTRAINT ck_work_order_task_position CHECK (position >= 0),
    CONSTRAINT ck_work_order_task_result CHECK (result IS NULL OR result IN ('DONE', 'NOT_DONE', 'NOT_APPLICABLE'))
);

CREATE INDEX ix_work_order_task_organization_work_order ON work_order_task (organization_id, work_order_id, position);

-- Labor hours per technician and day (FR-04), recorded from US-05.2.
CREATE TABLE work_order_labor (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    work_order_id   uuid         NOT NULL REFERENCES work_order (id),
    technician_id   uuid         NOT NULL REFERENCES app_user (id),
    work_date       date         NOT NULL,
    hours           numeric(5,2) NOT NULL,
    notes           varchar(1000),
    CONSTRAINT ck_work_order_labor_hours CHECK (hours > 0 AND hours <= 24)
);

CREATE INDEX ix_work_order_labor_organization_work_order ON work_order_labor (organization_id, work_order_id);
CREATE INDEX ix_work_order_labor_organization_technician ON work_order_labor (organization_id, technician_id, work_date);

-- Every status change and every change of technicians, never changed afterwards (FR-04: "every transition is
-- audited"). helper_ids is the list of helpers after the change.
CREATE TABLE work_order_status_history (
    id                          uuid        PRIMARY KEY,
    created_at                  timestamptz NOT NULL,
    organization_id             uuid        NOT NULL,
    work_order_id               uuid        NOT NULL REFERENCES work_order (id),
    -- 1, 2, 3, ... per order: keeps the order of entries written in the same instant (created, then assigned).
    sequence                    integer     NOT NULL,
    action                      varchar(20) NOT NULL,
    from_status                 varchar(20),
    to_status                   varchar(20) NOT NULL,
    reason                      varchar(500),
    -- Empty when the system made the change.
    changed_by                  uuid        REFERENCES app_user (id),
    lead_technician_id          uuid        REFERENCES app_user (id),
    previous_lead_technician_id uuid        REFERENCES app_user (id),
    helper_ids                  uuid[]      NOT NULL DEFAULT '{}',
    CONSTRAINT ck_work_order_status_history_action CHECK (action IN ('CREATED', 'ASSIGNED', 'REASSIGNED', 'STARTED',
        'HELD', 'RESUMED', 'COMPLETED', 'VERIFIED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT ck_work_order_status_history_from CHECK (from_status IS NULL OR from_status IN ('OPEN', 'ASSIGNED',
        'IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CLOSED', 'CANCELLED')),
    CONSTRAINT ck_work_order_status_history_to CHECK (to_status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD',
        'COMPLETED', 'CLOSED', 'CANCELLED')),
    CONSTRAINT ck_work_order_status_history_created CHECK ((action = 'CREATED') = (from_status IS NULL)),
    CONSTRAINT ck_work_order_status_history_sequence CHECK (sequence > 0),
    CONSTRAINT uk_work_order_status_history_sequence UNIQUE (organization_id, work_order_id, sequence)
);
