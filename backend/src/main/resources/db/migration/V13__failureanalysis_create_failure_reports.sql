-- Breakdown reports (US-06.1, FR-05). Each report gets a corrective work order with its priority calculated.

CREATE TABLE failure_report (
    id                     uuid          PRIMARY KEY,
    created_at             timestamptz   NOT NULL,
    updated_at             timestamptz   NOT NULL,
    version                bigint        NOT NULL DEFAULT 0,
    organization_id        uuid          NOT NULL,
    -- Shown as FR-000042; taken under a per-organization lock like work order numbers.
    number                 bigint        NOT NULL,
    equipment_id           uuid          NOT NULL REFERENCES equipment (id),
    component_id           uuid          REFERENCES equipment_component (id),
    failed_at              timestamptz   NOT NULL,
    symptoms               varchar(2000) NOT NULL,
    equipment_stopped      boolean       NOT NULL,
    category               varchar(20)   NOT NULL,
    status                 varchar(20)   NOT NULL DEFAULT 'REPORTED',
    -- What the reporter entered, kept as it was ...
    reported_severity      smallint      NOT NULL,
    reported_impact        smallint      NOT NULL,
    reported_safety_risk   smallint      NOT NULL,
    -- ... and the values that apply, confirmed or corrected by the maintenance manager (US-06.1, 06.1.5).
    severity               smallint      NOT NULL,
    production_impact      smallint      NOT NULL,
    safety_risk            smallint      NOT NULL,
    reported_by            uuid          NOT NULL REFERENCES app_user (id),
    -- Set in the same transaction that saves the report.
    work_order_id          uuid          REFERENCES work_order (id),
    assessment_confirmed_by uuid         REFERENCES app_user (id),
    assessment_confirmed_at timestamptz,
    CONSTRAINT uk_failure_report_organization_number UNIQUE (organization_id, number),
    CONSTRAINT uk_failure_report_organization_work_order UNIQUE (organization_id, work_order_id),
    CONSTRAINT ck_failure_report_number CHECK (number > 0),
    CONSTRAINT ck_failure_report_category CHECK (category IN ('MECHANICAL', 'ELECTRICAL', 'HYDRAULIC', 'PNEUMATIC',
                                                              'THERMAL', 'OPERATIONAL', 'ENVIRONMENTAL', 'UNKNOWN')),
    CONSTRAINT ck_failure_report_status CHECK (status IN ('REPORTED', 'IN_REPAIR', 'RESOLVED', 'CLOSED')),
    CONSTRAINT ck_failure_report_ratings CHECK (
        reported_severity BETWEEN 1 AND 5 AND reported_impact BETWEEN 1 AND 5 AND reported_safety_risk BETWEEN 1 AND 5
        AND severity BETWEEN 1 AND 5 AND production_impact BETWEEN 1 AND 5 AND safety_risk BETWEEN 1 AND 5),
    CONSTRAINT ck_failure_report_confirmed
        CHECK ((assessment_confirmed_by IS NULL) = (assessment_confirmed_at IS NULL))
);

CREATE INDEX ix_failure_report_organization_equipment ON failure_report (organization_id, equipment_id, failed_at);
CREATE INDEX ix_failure_report_organization_status ON failure_report (organization_id, status);
CREATE INDEX ix_failure_report_organization_created_at ON failure_report (organization_id, created_at);
