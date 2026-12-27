-- The remaining rules (US-13.3) and the review of finished recommendations after 90 days (US-13.4).
ALTER TABLE recommendation
    DROP CONSTRAINT ck_recommendation_rule,
    ADD CONSTRAINT ck_recommendation_rule CHECK (rule IN (
        'REPEAT_FAILURE', 'PM_OVERDUE', 'CRITICAL_STOCK_LOW', 'MTBF_DECLINING', 'MTTR_INCREASING',
        'REPEATED_CORRECTIVE', 'HIGH_DOWNTIME_COST')),
    -- EFFECTIVENESS_REVIEWED does not fit in 20 characters.
    ALTER COLUMN status TYPE varchar(30),
    DROP CONSTRAINT ck_recommendation_status,
    ADD CONSTRAINT ck_recommendation_status CHECK (status IN (
        'PENDING_REVIEW', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'EXPIRED', 'EFFECTIVENESS_REVIEWED')),
    DROP CONSTRAINT ck_recommendation_reviewed,
    ADD CONSTRAINT ck_recommendation_reviewed CHECK (
        (status = 'PENDING_REVIEW' AND reviewed_at IS NULL AND reviewed_by IS NULL)
        OR (status IN ('ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'EFFECTIVENESS_REVIEWED')
            AND reviewed_at IS NOT NULL AND reviewed_by IS NOT NULL)
        OR status = 'EXPIRED'),
    DROP CONSTRAINT ck_recommendation_closed,
    ADD CONSTRAINT ck_recommendation_closed
        CHECK ((status IN ('COMPLETED', 'EXPIRED', 'EFFECTIVENESS_REVIEWED')) = (closed_at IS NOT NULL));

-- Accepting a stock recommendation creates a draft purchase request (US-13.3).
ALTER TABLE recommendation_action
    DROP CONSTRAINT ck_recommendation_action_type,
    ADD CONSTRAINT ck_recommendation_action_type CHECK (type IN ('WORK_ORDER', 'INVESTIGATION', 'PURCHASE_REQUEST'));

-- Whether a completed recommendation helped (US-13.4): the measure of its rule in the 90 days before it was found and
-- in the 90 days after it was completed, what that suggests, and what a manager confirmed.
CREATE TABLE recommendation_review (
    id                uuid          PRIMARY KEY,
    created_at        timestamptz   NOT NULL,
    updated_at        timestamptz   NOT NULL,
    version           bigint        NOT NULL DEFAULT 0,
    organization_id   uuid          NOT NULL,
    recommendation_id uuid          NOT NULL REFERENCES recommendation (id),
    -- What was measured, for example "Mean time between failures", and its unit.
    measure           varchar(100)  NOT NULL,
    unit              varchar(20),
    -- Both empty when it could not be measured; the note says why.
    before_value      numeric(16, 2),
    after_value       numeric(16, 2),
    before_from       date          NOT NULL,
    before_to         date          NOT NULL,
    after_from        date          NOT NULL,
    after_to          date          NOT NULL,
    suggested_outcome varchar(20),
    note              varchar(500),
    outcome           varchar(20),
    confirmed_at      timestamptz,
    confirmed_by      uuid          REFERENCES app_user (id),
    confirmation_note varchar(500),
    CONSTRAINT uk_recommendation_review_organization_recommendation UNIQUE (organization_id, recommendation_id),
    CONSTRAINT ck_recommendation_review_values CHECK ((before_value IS NULL) = (after_value IS NULL)),
    CONSTRAINT ck_recommendation_review_suggestion CHECK (
        (suggested_outcome IS NULL) = (before_value IS NULL)
        AND (suggested_outcome IS NULL OR suggested_outcome IN ('IMPROVED', 'NO_CHANGE', 'WORSE'))),
    CONSTRAINT ck_recommendation_review_periods CHECK (before_from <= before_to AND after_from <= after_to),
    CONSTRAINT ck_recommendation_review_confirmed CHECK (
        (outcome IS NULL) = (confirmed_at IS NULL) AND (outcome IS NULL) = (confirmed_by IS NULL)
        AND (outcome IS NULL OR outcome IN ('IMPROVED', 'NO_CHANGE', 'WORSE')))
);

-- The results waiting for a manager.
CREATE INDEX ix_recommendation_review_organization_open
    ON recommendation_review (organization_id, recommendation_id) WHERE outcome IS NULL;
