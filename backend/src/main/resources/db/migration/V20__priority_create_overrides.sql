-- US-07.2, sub-task 07.2.1: a maintenance manager can override a work order's calculated priority with a written
-- reason, never below the safety minimum. Each override and each removal is stored and never changed, and the latest
-- row of an order says whether an override applies. Recalculations keep storing the calculated score and priority in
-- priority_assessment; the order keeps the overridden class (raised to a higher safety minimum, if one comes).
CREATE TABLE priority_override (
    id                  uuid         PRIMARY KEY,
    created_at          timestamptz  NOT NULL,
    organization_id     uuid         NOT NULL,
    work_order_id       uuid         NOT NULL REFERENCES work_order (id),
    -- The calculation the manager saw: its priority, score and safety minimum.
    assessment_id       uuid         NOT NULL REFERENCES priority_assessment (id),
    -- Empty when the override was removed and the calculated priority applies again.
    priority            varchar(10),
    -- The order's priority just before the change.
    previous_priority   varchar(10)  NOT NULL,
    reason              varchar(500),
    overridden_by       uuid         NOT NULL REFERENCES app_user (id),
    CONSTRAINT ck_priority_override_priority CHECK (priority IS NULL OR priority IN ('LOW', 'MEDIUM', 'HIGH',
                                                                                     'CRITICAL')),
    CONSTRAINT ck_priority_override_previous_priority CHECK (previous_priority IN ('LOW', 'MEDIUM', 'HIGH',
                                                                                   'CRITICAL')),
    -- An override always says why.
    CONSTRAINT ck_priority_override_reason CHECK (priority IS NULL OR length(btrim(reason)) > 0)
);

CREATE INDEX ix_priority_override_organization_work_order
    ON priority_override (organization_id, work_order_id, created_at);
CREATE INDEX ix_priority_override_organization_assessment ON priority_override (organization_id, assessment_id);
