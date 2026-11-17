-- Equipment registry (US-04.1, FR-02): equipment categories, equipment and equipment components.
-- Departments and locations belong to the organization module; equipment only refers to them by id.

CREATE TABLE equipment_category (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    name            varchar(100) NOT NULL,
    description     varchar(500),
    active          boolean      NOT NULL DEFAULT true
);

CREATE UNIQUE INDEX uk_equipment_category_organization_name ON equipment_category (organization_id, lower(name));

CREATE TABLE equipment (
    id                     uuid          PRIMARY KEY,
    created_at             timestamptz   NOT NULL,
    updated_at             timestamptz   NOT NULL,
    version                bigint        NOT NULL DEFAULT 0,
    organization_id        uuid          NOT NULL,
    -- Stored in upper case, so "prs-01" and "PRS-01" are the same code.
    asset_code             varchar(40)   NOT NULL,
    name                   varchar(150)  NOT NULL,
    description            varchar(1000),
    category_id            uuid          REFERENCES equipment_category (id),
    manufacturer           varchar(100),
    model_number           varchar(100),
    serial_number          varchar(100),
    department_id          uuid          REFERENCES department (id),
    location_id            uuid          REFERENCES location (id),
    purchase_date          date,
    installation_date      date,
    warranty_expiry        date,
    criticality            varchar(10)   NOT NULL,
    -- For sorting by criticality in its natural order (LOW = 1 ... CRITICAL = 4) instead of alphabetically.
    criticality_rank       smallint      GENERATED ALWAYS AS (CASE criticality WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2
                                                                  WHEN 'HIGH' THEN 3 ELSE 4 END) STORED,
    status                 varchar(20)   NOT NULL DEFAULT 'RUNNING',
    -- Empty: the department's rate applies, then the organization default.
    downtime_cost_per_hour numeric(14,2),
    -- Latest operating-hour reading; empty when the equipment has no hour meter.
    current_meter_reading  numeric(12,1),
    retired_at             timestamptz,
    retirement_reason      varchar(500),
    CONSTRAINT uk_equipment_organization_asset_code UNIQUE (organization_id, asset_code),
    CONSTRAINT ck_equipment_asset_code CHECK (asset_code ~ '^[A-Z0-9][A-Z0-9._/-]*$'),
    CONSTRAINT ck_equipment_criticality CHECK (criticality IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_equipment_status CHECK (status IN ('RUNNING', 'STOPPED', 'UNDER_MAINTENANCE', 'RETIRED')),
    CONSTRAINT ck_equipment_retired CHECK ((status = 'RETIRED') = (retired_at IS NOT NULL)),
    CONSTRAINT ck_equipment_downtime_cost CHECK (downtime_cost_per_hour IS NULL OR downtime_cost_per_hour >= 0),
    CONSTRAINT ck_equipment_meter_reading CHECK (current_meter_reading IS NULL OR current_meter_reading >= 0),
    CONSTRAINT ck_equipment_installation_date
        CHECK (installation_date IS NULL OR purchase_date IS NULL OR installation_date >= purchase_date)
);

-- The list is filtered by status, category, department and location, and searched by name.
CREATE INDEX ix_equipment_organization_status ON equipment (organization_id, status);
CREATE INDEX ix_equipment_organization_category ON equipment (organization_id, category_id);
CREATE INDEX ix_equipment_organization_department ON equipment (organization_id, department_id);
CREATE INDEX ix_equipment_organization_location ON equipment (organization_id, location_id);
CREATE INDEX ix_equipment_organization_name ON equipment (organization_id, lower(name));

-- The parts a machine is made of (a motor, a gearbox). Managed from US-04.4; failure reports can name one.
CREATE TABLE equipment_component (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    equipment_id    uuid         NOT NULL REFERENCES equipment (id),
    name            varchar(100) NOT NULL,
    manufacturer    varchar(100),
    part_number     varchar(100),
    serial_number   varchar(100),
    description     varchar(500),
    active          boolean      NOT NULL DEFAULT true
);

CREATE UNIQUE INDEX uk_equipment_component_organization_equipment_name
    ON equipment_component (organization_id, equipment_id, lower(name));
