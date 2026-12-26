-- Effectiveness of completed investigations (US-10.6): whether a similar failure happened again in the 90 days after
-- an investigation was completed. One row per completion, written once when the answer is known; never changed.

CREATE TABLE investigation_effectiveness_check (
    id                 uuid         PRIMARY KEY,
    created_at         timestamptz  NOT NULL,
    organization_id    uuid         NOT NULL,
    investigation_id   uuid         NOT NULL REFERENCES investigation (id),
    -- The investigation's reopened_count when it was checked: each completion is checked once.
    round              integer      NOT NULL,
    -- The completion that was checked (investigation.completed_at is cleared when it is reopened).
    completed_at       timestamptz  NOT NULL,
    outcome            varchar(20)  NOT NULL,
    -- The first similar failure after the completion.
    failure_report_id  uuid         REFERENCES failure_report (id),
    CONSTRAINT uk_investigation_effectiveness_check_organization_round
        UNIQUE (organization_id, investigation_id, round),
    CONSTRAINT ck_investigation_effectiveness_check_round CHECK (round >= 0),
    CONSTRAINT ck_investigation_effectiveness_check_outcome CHECK (outcome IN ('EFFECTIVE', 'RECURRED')),
    CONSTRAINT ck_investigation_effectiveness_check_failure
        CHECK ((outcome = 'RECURRED') = (failure_report_id IS NOT NULL))
);

-- Finding the completed investigations whose check is due.
CREATE INDEX ix_investigation_organization_completed_at ON investigation (organization_id, completed_at)
    WHERE status = 'COMPLETED';
