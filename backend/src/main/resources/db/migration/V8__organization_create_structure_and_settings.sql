-- Organization: factory details, settings, departments and locations (US-03.2, US-03.4; specification FR-01,
-- FR-02 and 10.1). Every table is organization-owned (specification 8.4).

-- One row per organization: its factory details. organization_id is the organization's id; the row's own id is
-- never exposed.
CREATE TABLE organization (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    name            varchar(200) NOT NULL,
    address         varchar(500),
    city            varchar(100),
    country         varchar(100),
    contact_email   varchar(254),
    contact_phone   varchar(50),
    CONSTRAINT uk_organization_organization UNIQUE (organization_id)
);

-- One row per organization: the configurable values used by the other modules (FR-01). Defaults are the ones
-- in the specification.
CREATE TABLE organization_settings (
    id                                  uuid          PRIMARY KEY,
    created_at                          timestamptz   NOT NULL,
    updated_at                          timestamptz   NOT NULL,
    version                             bigint        NOT NULL DEFAULT 0,
    organization_id                     uuid          NOT NULL,
    -- IANA time zone (for example Asia/Colombo); reporting periods and the 01:00 scheduler use it (FR-03, FR-09).
    time_zone                           varchar(64)   NOT NULL,
    -- ISO 4217 code; every amount of money in the organization is in this currency.
    currency                            char(3)       NOT NULL,
    -- Working calendar: hours the equipment is meant to run on each weekday (FR-09, default 24 x 7).
    working_hours_monday                numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_tuesday               numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_wednesday             numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_thursday              numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_friday                numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_saturday              numeric(4,2)  NOT NULL DEFAULT 24,
    working_hours_sunday                numeric(4,2)  NOT NULL DEFAULT 24,
    -- Priority engine weights (FR-07); they must add up to exactly 1.00.
    priority_weight_criticality         numeric(3,2)  NOT NULL DEFAULT 0.20,
    priority_weight_severity            numeric(3,2)  NOT NULL DEFAULT 0.25,
    priority_weight_impact              numeric(3,2)  NOT NULL DEFAULT 0.20,
    priority_weight_safety              numeric(3,2)  NOT NULL DEFAULT 0.25,
    priority_weight_urgency             numeric(3,2)  NOT NULL DEFAULT 0.10,
    -- Repeat-failure detection (FR-06 D).
    repeat_failure_threshold            integer       NOT NULL DEFAULT 3,
    repeat_failure_window_days          integer       NOT NULL DEFAULT 30,
    -- Costs (FR-02, FR-09).
    default_downtime_cost_per_hour      numeric(14,2) NOT NULL DEFAULT 0,
    labor_rate_per_hour                 numeric(14,2) NOT NULL DEFAULT 0,
    -- Preventive maintenance (FR-03).
    pm_lead_time_days                   integer       NOT NULL DEFAULT 7,
    pm_grace_period_days                integer       NOT NULL DEFAULT 0,
    -- Recommendation thresholds (FR-10). An empty monthly downtime cost threshold turns HIGH_DOWNTIME_COST off.
    rec_pm_overdue_days                 integer       NOT NULL DEFAULT 3,
    rec_comparison_window_days          integer       NOT NULL DEFAULT 90,
    rec_mtbf_decline_percent            integer       NOT NULL DEFAULT 20,
    rec_mttr_increase_percent           integer       NOT NULL DEFAULT 20,
    rec_min_events_per_window           integer       NOT NULL DEFAULT 3,
    rec_repeated_corrective_count       integer       NOT NULL DEFAULT 3,
    rec_repeated_corrective_days        integer       NOT NULL DEFAULT 60,
    rec_monthly_downtime_cost_threshold numeric(14,2),
    -- FR-09: use the hour-meter difference as operating time when readings cover the period.
    meter_based_operating_time          boolean       NOT NULL DEFAULT false,
    CONSTRAINT uk_organization_settings_organization UNIQUE (organization_id),
    CONSTRAINT ck_organization_settings_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_organization_settings_working_hours CHECK (
        working_hours_monday BETWEEN 0 AND 24 AND working_hours_tuesday BETWEEN 0 AND 24
        AND working_hours_wednesday BETWEEN 0 AND 24 AND working_hours_thursday BETWEEN 0 AND 24
        AND working_hours_friday BETWEEN 0 AND 24 AND working_hours_saturday BETWEEN 0 AND 24
        AND working_hours_sunday BETWEEN 0 AND 24
        AND working_hours_monday + working_hours_tuesday + working_hours_wednesday + working_hours_thursday
            + working_hours_friday + working_hours_saturday + working_hours_sunday > 0),
    CONSTRAINT ck_organization_settings_priority_weights CHECK (
        priority_weight_criticality BETWEEN 0 AND 1 AND priority_weight_severity BETWEEN 0 AND 1
        AND priority_weight_impact BETWEEN 0 AND 1 AND priority_weight_safety BETWEEN 0 AND 1
        AND priority_weight_urgency BETWEEN 0 AND 1
        AND priority_weight_criticality + priority_weight_severity + priority_weight_impact
            + priority_weight_safety + priority_weight_urgency = 1.00),
    CONSTRAINT ck_organization_settings_repeat_failure CHECK (
        repeat_failure_threshold BETWEEN 2 AND 10 AND repeat_failure_window_days BETWEEN 7 AND 365),
    CONSTRAINT ck_organization_settings_costs CHECK (
        default_downtime_cost_per_hour >= 0 AND labor_rate_per_hour >= 0
        AND (rec_monthly_downtime_cost_threshold IS NULL OR rec_monthly_downtime_cost_threshold >= 0)),
    CONSTRAINT ck_organization_settings_preventive CHECK (
        pm_lead_time_days BETWEEN 0 AND 365 AND pm_grace_period_days BETWEEN 0 AND 365),
    CONSTRAINT ck_organization_settings_recommendations CHECK (
        rec_pm_overdue_days BETWEEN 1 AND 365 AND rec_comparison_window_days BETWEEN 30 AND 365
        AND rec_mtbf_decline_percent BETWEEN 1 AND 100 AND rec_mttr_increase_percent BETWEEN 1 AND 1000
        AND rec_min_events_per_window BETWEEN 1 AND 100 AND rec_repeated_corrective_count BETWEEN 2 AND 50
        AND rec_repeated_corrective_days BETWEEN 1 AND 365)
);

-- Departments. Never deleted (equipment and people refer to them); deactivated instead. The downtime cost per hour
-- is used for equipment without its own rate, before the organization default (FR-02).
CREATE TABLE department (
    id                     uuid          PRIMARY KEY,
    created_at             timestamptz   NOT NULL,
    updated_at             timestamptz   NOT NULL,
    version                bigint        NOT NULL DEFAULT 0,
    organization_id        uuid          NOT NULL,
    name                   varchar(100)  NOT NULL,
    code                   varchar(20),
    description            varchar(500),
    downtime_cost_per_hour numeric(14,2),
    active                 boolean       NOT NULL DEFAULT true,
    CONSTRAINT uk_department_organization_code UNIQUE (organization_id, code),
    CONSTRAINT ck_department_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]*$'),
    CONSTRAINT ck_department_downtime_cost CHECK (downtime_cost_per_hour IS NULL OR downtime_cost_per_hour >= 0)
);

CREATE UNIQUE INDEX uk_department_organization_name ON department (organization_id, lower(name));

-- Locations form a hierarchy: site > area > production line (FR-02). A site has no parent, an area's parent is a
-- site and a line's parent is an area (the last two are checked by the application). Never deleted.
CREATE TABLE location (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    type            varchar(20)  NOT NULL,
    parent_id       uuid         REFERENCES location (id),
    name            varchar(100) NOT NULL,
    description     varchar(500),
    active          boolean      NOT NULL DEFAULT true,
    CONSTRAINT ck_location_type CHECK (type IN ('SITE', 'AREA', 'PRODUCTION_LINE')),
    CONSTRAINT ck_location_parent CHECK ((type = 'SITE') = (parent_id IS NULL))
);

-- Names are unique among siblings; sites (no parent) count as siblings of each other.
CREATE UNIQUE INDEX uk_location_organization_parent_name
    ON location (organization_id, parent_id, lower(name)) NULLS NOT DISTINCT;
