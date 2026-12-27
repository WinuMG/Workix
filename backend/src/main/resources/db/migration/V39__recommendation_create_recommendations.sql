-- Maintenance recommendations (US-13.1, US-13.2; FR-10): what the rules found, with the evidence behind it, what a
-- manager decided and the work that came of it.

CREATE TABLE recommendation (
    id                   uuid         PRIMARY KEY,
    created_at           timestamptz  NOT NULL,
    updated_at           timestamptz  NOT NULL,
    version              bigint       NOT NULL DEFAULT 0,
    organization_id      uuid         NOT NULL,
    -- Shown as REC-000042.
    number               bigint       NOT NULL,
    rule                 varchar(30)  NOT NULL,
    -- What it is about. No foreign key: equipment and parts belong to other modules.
    subject_type         varchar(20)  NOT NULL,
    subject_id           uuid         NOT NULL,
    priority             varchar(10)  NOT NULL,
    priority_rank        smallint     GENERATED ALWAYS AS (CASE priority WHEN 'CRITICAL' THEN 4 WHEN 'HIGH' THEN 3
                                                                         WHEN 'MEDIUM' THEN 2 ELSE 1 END) STORED,
    status               varchar(20)  NOT NULL DEFAULT 'PENDING_REVIEW',
    summary              varchar(500) NOT NULL,
    -- The measured values, the thresholds they passed and the records behind them.
    evidence             jsonb        NOT NULL,
    generated_at         timestamptz  NOT NULL,
    evidence_updated_at  timestamptz  NOT NULL,
    reviewed_at          timestamptz,
    reviewed_by          uuid         REFERENCES app_user (id),
    -- Why it was rejected (required then), or a note to the acceptance.
    review_note          varchar(500),
    -- When it was completed or expired, and for an expired one why.
    closed_at            timestamptz,
    closing_note         varchar(500),
    -- For a rejected one: when the condition was first gone again. Until then the rule stays quiet for a while.
    condition_cleared_at timestamptz,
    CONSTRAINT uk_recommendation_organization_number UNIQUE (organization_id, number),
    CONSTRAINT ck_recommendation_number CHECK (number > 0),
    CONSTRAINT ck_recommendation_rule CHECK (rule IN ('REPEAT_FAILURE', 'PM_OVERDUE', 'CRITICAL_STOCK_LOW')),
    CONSTRAINT ck_recommendation_subject_type CHECK (subject_type IN ('EQUIPMENT', 'SPARE_PART')),
    CONSTRAINT ck_recommendation_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_recommendation_status CHECK (status IN ('PENDING_REVIEW', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED',
                                                          'REJECTED', 'EXPIRED')),
    CONSTRAINT ck_recommendation_evidence CHECK (jsonb_typeof(evidence) = 'object'),
    CONSTRAINT ck_recommendation_reviewed CHECK (
        (status IN ('PENDING_REVIEW') AND reviewed_at IS NULL AND reviewed_by IS NULL)
        OR (status IN ('ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED') AND reviewed_at IS NOT NULL
            AND reviewed_by IS NOT NULL)
        OR status = 'EXPIRED'),
    CONSTRAINT ck_recommendation_rejection_reason CHECK (status <> 'REJECTED' OR review_note IS NOT NULL),
    CONSTRAINT ck_recommendation_closed CHECK ((status IN ('COMPLETED', 'EXPIRED')) = (closed_at IS NOT NULL))
);

-- At most one open recommendation per rule and subject (FR-10), whatever the application does.
CREATE UNIQUE INDEX uk_recommendation_organization_open
    ON recommendation (organization_id, rule, subject_id)
    WHERE status IN ('PENDING_REVIEW', 'ACCEPTED', 'IN_PROGRESS');
-- The list: by status, the most urgent first.
CREATE INDEX ix_recommendation_organization_status
    ON recommendation (organization_id, status, priority_rank DESC, generated_at DESC);
-- The latest one of a rule about a subject.
CREATE INDEX ix_recommendation_organization_subject ON recommendation (organization_id, rule, subject_id, number DESC);

-- The work an accepted recommendation led to. The recommendation is completed when all of it is finished.
CREATE TABLE recommendation_action (
    id                uuid        PRIMARY KEY,
    created_at        timestamptz NOT NULL,
    updated_at        timestamptz NOT NULL,
    version           bigint      NOT NULL DEFAULT 0,
    organization_id   uuid        NOT NULL,
    recommendation_id uuid        NOT NULL REFERENCES recommendation (id),
    type              varchar(20) NOT NULL,
    -- The work order or investigation. No foreign key: they belong to other modules.
    target_id         uuid        NOT NULL,
    status            varchar(20) NOT NULL DEFAULT 'OPEN',
    finished_at       timestamptz,
    CONSTRAINT uk_recommendation_action_organization_target
        UNIQUE (organization_id, recommendation_id, type, target_id),
    CONSTRAINT ck_recommendation_action_type CHECK (type IN ('WORK_ORDER', 'INVESTIGATION')),
    CONSTRAINT ck_recommendation_action_status CHECK (status IN ('OPEN', 'DONE', 'CANCELLED')),
    CONSTRAINT ck_recommendation_action_finished CHECK ((status = 'OPEN') = (finished_at IS NULL))
);

-- Which recommendations wait for a work order or an investigation.
CREATE INDEX ix_recommendation_action_organization_target
    ON recommendation_action (organization_id, type, target_id) WHERE status = 'OPEN';

-- One row per night and organization in which the rules ran, so they run once a night and a missed night is caught up.
CREATE TABLE recommendation_run (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    organization_id uuid        NOT NULL,
    -- The day in the factory's time zone.
    run_on          date        NOT NULL,
    CONSTRAINT uk_recommendation_run_organization_run_on UNIQUE (organization_id, run_on)
);
