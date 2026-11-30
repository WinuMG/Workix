-- Executing, verifying and cancelling work orders (US-05.2, US-05.3, FR-04): holds, completion, actual duration,
-- labor hours per technician and progress notes.

ALTER TABLE work_order
    ADD COLUMN hold_note         varchar(500),
    -- What the technicians did and which parts they used, required to complete (FR-04).
    ADD COLUMN work_notes        varchar(4000),
    ADD COLUMN parts_used        varchar(2000),
    -- Actual duration: time spent IN_PROGRESS (holds excluded), added up each time the work stops.
    ADD COLUMN in_progress_since timestamptz,
    ADD COLUMN worked_seconds    bigint NOT NULL DEFAULT 0;

ALTER TABLE work_order
    ADD CONSTRAINT ck_work_order_worked_seconds CHECK (worked_seconds >= 0),
    ADD CONSTRAINT ck_work_order_in_progress_since CHECK ((status = 'IN_PROGRESS') = (in_progress_since IS NOT NULL)),
    ADD CONSTRAINT ck_work_order_hold CHECK ((status = 'ON_HOLD') = (hold_reason IS NOT NULL)),
    ADD CONSTRAINT ck_work_order_started
        CHECK (status NOT IN ('IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CLOSED') OR started_at IS NOT NULL),
    ADD CONSTRAINT ck_work_order_completed CHECK (status NOT IN ('COMPLETED', 'CLOSED')
        OR (completed_at IS NOT NULL AND work_notes IS NOT NULL AND parts_used IS NOT NULL)),
    -- CLOSED records who verified the work and when (FR-04).
    ADD CONSTRAINT ck_work_order_closed CHECK (status <> 'CLOSED'
        OR (verified_by IS NOT NULL AND verified_at IS NOT NULL AND closed_at IS NOT NULL)),
    ADD CONSTRAINT ck_work_order_cancelled
        CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL AND cancellation_reason IS NOT NULL));

-- Who entered the hours: the technician themselves, or their lead or a manager for them.
ALTER TABLE work_order_labor
    ADD COLUMN recorded_by uuid NOT NULL REFERENCES app_user (id);

-- Progress notes written while the work is done (US-05.2). Never changed once written.
CREATE TABLE work_order_note (
    id              uuid          PRIMARY KEY,
    created_at      timestamptz   NOT NULL,
    organization_id uuid          NOT NULL,
    work_order_id   uuid          NOT NULL REFERENCES work_order (id),
    author_id       uuid          NOT NULL REFERENCES app_user (id),
    text            varchar(2000) NOT NULL
);

CREATE INDEX ix_work_order_note_organization_work_order ON work_order_note (organization_id, work_order_id, created_at);
