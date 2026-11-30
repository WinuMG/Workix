-- Priority engine (US-07.1 core, FR-07): the weights each calculation used, and every calculation, never changed.

-- One row per distinct set of weights an organization calculated with. Changing the weights in the settings gives
-- the next calculation a new algorithm version (PRI-1.0, PRI-1.1, ...); stored calculations keep theirs.
CREATE TABLE priority_weight_set (
    id                 uuid         PRIMARY KEY,
    created_at         timestamptz  NOT NULL,
    organization_id    uuid         NOT NULL,
    algorithm_version  varchar(20)  NOT NULL,
    weight_criticality numeric(3,2) NOT NULL,
    weight_severity    numeric(3,2) NOT NULL,
    weight_impact      numeric(3,2) NOT NULL,
    weight_safety      numeric(3,2) NOT NULL,
    weight_urgency     numeric(3,2) NOT NULL,
    CONSTRAINT uk_priority_weight_set_version UNIQUE (organization_id, algorithm_version),
    CONSTRAINT uk_priority_weight_set_weights UNIQUE (organization_id, weight_criticality, weight_severity,
                                                      weight_impact, weight_safety, weight_urgency),
    CONSTRAINT ck_priority_weight_set_range CHECK (
        weight_criticality BETWEEN 0 AND 1 AND weight_severity BETWEEN 0 AND 1 AND weight_impact BETWEEN 0 AND 1
        AND weight_safety BETWEEN 0 AND 1 AND weight_urgency BETWEEN 0 AND 1),
    CONSTRAINT ck_priority_weight_set_total CHECK (
        weight_criticality + weight_severity + weight_impact + weight_safety + weight_urgency = 1.00)
);

-- Every calculation with its inputs, weights, contributions and result (FR-07: stored calculations are never changed).
CREATE TABLE priority_assessment (
    id                       uuid         PRIMARY KEY,
    created_at               timestamptz  NOT NULL,
    organization_id          uuid         NOT NULL,
    work_order_id            uuid         NOT NULL REFERENCES work_order (id),
    weight_set_id            uuid         NOT NULL REFERENCES priority_weight_set (id),
    cause                    varchar(30)  NOT NULL,
    rating_criticality       smallint     NOT NULL,
    rating_severity          smallint     NOT NULL,
    rating_impact            smallint     NOT NULL,
    rating_safety            smallint     NOT NULL,
    rating_urgency           smallint     NOT NULL,
    contribution_criticality numeric(4,2) NOT NULL,
    contribution_severity    numeric(4,2) NOT NULL,
    contribution_impact      numeric(4,2) NOT NULL,
    contribution_safety      numeric(4,2) NOT NULL,
    contribution_urgency     numeric(4,2) NOT NULL,
    -- Rounded half up to two decimals before it is classified.
    score                    numeric(3,2) NOT NULL,
    score_priority           varchar(10)  NOT NULL,
    -- Empty unless the safety rating forces a minimum: R = 4 at least HIGH, R = 5 CRITICAL.
    safety_minimum           varchar(10),
    priority                 varchar(10)  NOT NULL,
    CONSTRAINT ck_priority_assessment_cause CHECK (cause IN ('WORK_ORDER_CREATED', 'ASSESSMENT_CORRECTED')),
    CONSTRAINT ck_priority_assessment_ratings CHECK (
        rating_criticality BETWEEN 1 AND 5 AND rating_severity BETWEEN 1 AND 5 AND rating_impact BETWEEN 1 AND 5
        AND rating_safety BETWEEN 1 AND 5 AND rating_urgency BETWEEN 1 AND 5),
    CONSTRAINT ck_priority_assessment_score CHECK (score BETWEEN 1.00 AND 5.00),
    CONSTRAINT ck_priority_assessment_score_priority CHECK (score_priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_priority_assessment_safety_minimum CHECK (safety_minimum IS NULL OR safety_minimum IN ('HIGH',
                                                                                                         'CRITICAL')),
    CONSTRAINT ck_priority_assessment_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);

CREATE INDEX ix_priority_assessment_organization_work_order
    ON priority_assessment (organization_id, work_order_id, created_at);
CREATE INDEX ix_priority_assessment_organization_weight_set ON priority_assessment (organization_id, weight_set_id);
