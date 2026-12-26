-- Failure investigations (US-10.1, US-10.2, US-10.3): why a breakdown happened, found by an investigator with a
-- 5 Whys chain, with findings along the way. A failure report that is covered by an investigation cannot close until
-- the investigation is complete (US-06.3, 10.2.2).

CREATE TABLE investigation (
    id                   uuid          PRIMARY KEY,
    created_at           timestamptz   NOT NULL,
    updated_at           timestamptz   NOT NULL,
    version              bigint        NOT NULL DEFAULT 0,
    organization_id      uuid          NOT NULL,
    -- Shown as INV-000042; taken under a per-organization lock like failure report numbers.
    number               bigint        NOT NULL,
    -- The breakdown that started it; a repeat-failure investigation covers more (investigation_failure).
    failure_report_id    uuid          NOT NULL REFERENCES failure_report (id),
    equipment_id         uuid          NOT NULL REFERENCES equipment (id),
    category             varchar(20)   NOT NULL,
    -- SEVERITY: severity or safety risk 4 or more (FR-05); REPEAT_FAILURE: US-10.1; MANUAL: opened by a manager.
    trigger              varchar(20)   NOT NULL,
    status               varchar(20)   NOT NULL DEFAULT 'OPEN',
    investigator_id      uuid          REFERENCES app_user (id),
    assigned_at          timestamptz,
    due_date             date          NOT NULL,
    root_cause_category  varchar(20),
    root_cause_summary   varchar(1000),
    completed_at         timestamptz,
    completed_by         uuid          REFERENCES app_user (id),
    cancelled_at         timestamptz,
    cancelled_by         uuid          REFERENCES app_user (id),
    cancellation_reason  varchar(500),
    reopened_count       integer       NOT NULL DEFAULT 0,
    -- Empty when the system opened it.
    opened_by            uuid          REFERENCES app_user (id),
    CONSTRAINT uk_investigation_organization_number UNIQUE (organization_id, number),
    CONSTRAINT ck_investigation_number CHECK (number > 0),
    CONSTRAINT ck_investigation_category CHECK (category IN ('MECHANICAL', 'ELECTRICAL', 'HYDRAULIC', 'PNEUMATIC',
                                                             'THERMAL', 'OPERATIONAL', 'ENVIRONMENTAL', 'UNKNOWN')),
    CONSTRAINT ck_investigation_trigger CHECK (trigger IN ('SEVERITY', 'REPEAT_FAILURE', 'MANUAL')),
    CONSTRAINT ck_investigation_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT ck_investigation_root_cause_category CHECK (root_cause_category IS NULL OR root_cause_category IN (
        'MACHINE', 'METHOD', 'MATERIAL', 'MAN', 'MEASUREMENT', 'ENVIRONMENT')),
    CONSTRAINT ck_investigation_assigned CHECK ((investigator_id IS NULL) = (assigned_at IS NULL)),
    -- A complete investigation names its root cause.
    CONSTRAINT ck_investigation_completed CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)
        AND (status <> 'COMPLETED' OR (completed_by IS NOT NULL AND root_cause_category IS NOT NULL
                                       AND root_cause_summary IS NOT NULL))),
    CONSTRAINT ck_investigation_cancelled CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)
        AND (status <> 'CANCELLED' OR cancellation_reason IS NOT NULL)),
    CONSTRAINT ck_investigation_reopened_count CHECK (reopened_count >= 0)
);

CREATE INDEX ix_investigation_organization_status_due ON investigation (organization_id, status, due_date);
CREATE INDEX ix_investigation_organization_equipment_category
    ON investigation (organization_id, equipment_id, category, status);
CREATE INDEX ix_investigation_organization_investigator ON investigation (organization_id, investigator_id);
CREATE INDEX ix_investigation_organization_created_at ON investigation (organization_id, created_at);

-- The failure reports an investigation covers: the one that started it, the repeated failures it was opened for and
-- failures of the same kind reported while it was open. A report is covered by one investigation at most.
CREATE TABLE investigation_failure (
    id                 uuid         PRIMARY KEY,
    created_at         timestamptz  NOT NULL,
    organization_id    uuid         NOT NULL,
    investigation_id   uuid         NOT NULL REFERENCES investigation (id),
    failure_report_id  uuid         NOT NULL REFERENCES failure_report (id),
    CONSTRAINT uk_investigation_failure_organization_report UNIQUE (organization_id, failure_report_id)
);

CREATE INDEX ix_investigation_failure_organization_investigation
    ON investigation_failure (organization_id, investigation_id);

-- What the investigator found along the way; never changed.
CREATE TABLE investigation_finding (
    id                uuid           PRIMARY KEY,
    created_at        timestamptz    NOT NULL,
    organization_id   uuid           NOT NULL,
    investigation_id  uuid           NOT NULL REFERENCES investigation (id),
    text              varchar(2000)  NOT NULL,
    author_id         uuid           NOT NULL REFERENCES app_user (id)
);

CREATE INDEX ix_investigation_finding_organization_investigation
    ON investigation_finding (organization_id, investigation_id, created_at);

-- The 5 Whys chain (US-10.3), in order; one step is the root cause. Saving the chain replaces it, so both rules are
-- checked at commit: the old steps are deleted after the new ones are written.
CREATE TABLE investigation_why (
    id                uuid           PRIMARY KEY,
    created_at        timestamptz    NOT NULL,
    organization_id   uuid           NOT NULL,
    investigation_id  uuid           NOT NULL REFERENCES investigation (id),
    position          smallint       NOT NULL,
    question          varchar(500)   NOT NULL,
    answer            varchar(1000)  NOT NULL,
    root_cause        boolean        NOT NULL DEFAULT false,
    CONSTRAINT ck_investigation_why_position CHECK (position BETWEEN 1 AND 7),
    CONSTRAINT uk_investigation_why_organization_position UNIQUE (organization_id, investigation_id, position)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ex_investigation_why_one_root_cause
        EXCLUDE USING btree (organization_id WITH =, investigation_id WITH =) WHERE (root_cause)
        DEFERRABLE INITIALLY DEFERRED
);

-- Repeat failures found (US-10.1): the evidence behind a REPEAT_FAILURE investigation; never changed.
CREATE TABLE repeat_failure_alert (
    id                 uuid         PRIMARY KEY,
    created_at         timestamptz  NOT NULL,
    organization_id    uuid         NOT NULL,
    equipment_id       uuid         NOT NULL REFERENCES equipment (id),
    category           varchar(20)  NOT NULL,
    -- The report that reached the limit.
    failure_report_id  uuid         NOT NULL REFERENCES failure_report (id),
    investigation_id   uuid         NOT NULL REFERENCES investigation (id),
    failure_count      integer      NOT NULL,
    threshold          integer      NOT NULL,
    window_days        integer      NOT NULL,
    CONSTRAINT ck_repeat_failure_alert_counts CHECK (threshold >= 2 AND failure_count >= threshold
                                                     AND window_days > 0)
);

CREATE INDEX ix_repeat_failure_alert_organization_equipment
    ON repeat_failure_alert (organization_id, equipment_id, category, created_at);
