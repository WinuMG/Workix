-- Report files made in the background (US-12.4): exports of more than 50,000 rows, and any other on request. The file
-- is kept in the database until it expires, so every instance of the application can offer it for download.

CREATE TABLE report_export (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    requested_by    uuid         NOT NULL REFERENCES app_user (id),
    requested_at    timestamptz  NOT NULL,
    report_type     varchar(40)  NOT NULL,
    format          varchar(10)  NOT NULL,
    -- What the report is about. No foreign keys: the records belong to other modules and are never deleted.
    period_from     date,
    period_to       date,
    equipment_id    uuid,
    department_id   uuid,
    part_id         uuid,
    action_status   varchar(20),
    -- The same in words, as it was when the report was requested.
    summary         varchar(500) NOT NULL,
    status          varchar(20)  NOT NULL DEFAULT 'PENDING',
    finished_at     timestamptz,
    -- Afterwards the export and its file are deleted.
    expires_at      timestamptz,
    file_name       varchar(200),
    file_size       bigint,
    row_count       bigint,
    CONSTRAINT ck_report_export_report_type CHECK (report_type IN (
        'EQUIPMENT_HISTORY', 'DOWNTIME', 'MAINTENANCE_PERFORMANCE', 'INVENTORY_MOVEMENTS', 'CAPA_STATUS')),
    CONSTRAINT ck_report_export_format CHECK (format IN ('CSV', 'PDF')),
    CONSTRAINT ck_report_export_status CHECK (status IN ('PENDING', 'READY', 'FAILED')),
    CONSTRAINT ck_report_export_finished CHECK (
        (status = 'PENDING') = (finished_at IS NULL) AND (finished_at IS NULL) = (expires_at IS NULL)),
    CONSTRAINT ck_report_export_file CHECK (
        (status = 'READY') = (file_name IS NOT NULL AND file_size IS NOT NULL AND row_count IS NOT NULL))
);

-- Someone's own exports, newest first.
CREATE INDEX ix_report_export_requested_by ON report_export (organization_id, requested_by, requested_at DESC, id DESC);
-- What the clean-up job looks for.
CREATE INDEX ix_report_export_status ON report_export (organization_id, status, expires_at);

-- The file in pieces of at most 1 MiB, so neither writing nor sending it needs all of it in memory.
CREATE TABLE report_export_chunk (
    organization_id uuid    NOT NULL,
    export_id       uuid    NOT NULL REFERENCES report_export (id) ON DELETE CASCADE,
    position        integer NOT NULL,
    content         bytea   NOT NULL,
    -- Also what deleting an export looks for.
    PRIMARY KEY (export_id, position),
    CONSTRAINT uk_report_export_chunk_position UNIQUE (organization_id, export_id, position),
    CONSTRAINT ck_report_export_chunk_position CHECK (position >= 0)
);

-- The reports read whole periods of one organization.
CREATE INDEX ix_stock_movement_organization_created_at ON stock_movement (organization_id, created_at, id);
CREATE INDEX ix_work_order_organization_history ON work_order (organization_id, (coalesce(started_at, created_at)));
