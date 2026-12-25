-- Downtime events (US-06.2): the periods a piece of equipment could not run, with the reason and the production
-- impact, linked to the breakdown report and work order behind them. Reliability figures (MTBF, MTTR, availability,
-- downtime cost) are calculated from these rows, so they must never overlap (specification 10.3).

CREATE TABLE downtime_event (
    id                 uuid          PRIMARY KEY,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    version            bigint        NOT NULL DEFAULT 0,
    organization_id    uuid          NOT NULL,
    equipment_id       uuid          NOT NULL REFERENCES equipment (id),
    started_at         timestamptz   NOT NULL,
    -- Empty while the equipment is still down.
    ended_at           timestamptz,
    reason             varchar(30)   NOT NULL,
    production_impact  varchar(20)   NOT NULL,
    -- Units of product not made because of it, when known.
    lost_production    numeric(12,3),
    notes              varchar(1000),
    -- BREAKDOWN: opened by a breakdown report that stopped the equipment; MANUAL: recorded by a person;
    -- SPLIT: the second part of a split event.
    source             varchar(20)   NOT NULL,
    failure_report_id  uuid          REFERENCES failure_report (id),
    work_order_id      uuid          REFERENCES work_order (id),
    -- The event that opened it (FailureReported), so a redelivered event opens nothing twice.
    source_event_id    uuid,
    opened_by          uuid          REFERENCES app_user (id),
    closed_by          uuid          REFERENCES app_user (id),
    CONSTRAINT ck_downtime_event_period CHECK (ended_at IS NULL OR ended_at > started_at),
    CONSTRAINT ck_downtime_event_reason CHECK (reason IN ('BREAKDOWN', 'PLANNED_MAINTENANCE', 'SETUP_CHANGEOVER',
                                                          'WAITING_FOR_PARTS', 'WAITING_FOR_TECHNICIAN',
                                                          'MATERIAL_SHORTAGE', 'UTILITY_FAILURE', 'QUALITY_ISSUE',
                                                          'OPERATOR_UNAVAILABLE', 'OTHER')),
    CONSTRAINT ck_downtime_event_production_impact CHECK (production_impact IN ('NONE', 'REDUCED', 'STOPPED')),
    CONSTRAINT ck_downtime_event_lost_production CHECK (lost_production IS NULL OR lost_production >= 0),
    CONSTRAINT ck_downtime_event_source CHECK (source IN ('BREAKDOWN', 'MANUAL', 'SPLIT')),
    CONSTRAINT ck_downtime_event_closed_by CHECK (closed_by IS NULL OR ended_at IS NOT NULL),
    -- No two periods of one piece of equipment overlap. Periods are half-open [start, end), so the two parts of a
    -- split event touch without overlapping; an open period runs to infinity, so there is at most one open event per
    -- equipment. Checked on every statement (not deferred), so a service can tell the user which period clashes.
    CONSTRAINT ex_downtime_event_no_overlap
        EXCLUDE USING gist (organization_id WITH =, equipment_id WITH =,
                            tstzrange(started_at, ended_at, '[)') WITH &&)
);

CREATE UNIQUE INDEX uk_downtime_event_source_event
    ON downtime_event (organization_id, source_event_id) WHERE source_event_id IS NOT NULL;
CREATE INDEX ix_downtime_event_organization_equipment ON downtime_event (organization_id, equipment_id, started_at);
CREATE INDEX ix_downtime_event_organization_started_at ON downtime_event (organization_id, started_at);
CREATE INDEX ix_downtime_event_organization_work_order
    ON downtime_event (organization_id, work_order_id) WHERE work_order_id IS NOT NULL;
CREATE INDEX ix_downtime_event_organization_failure_report
    ON downtime_event (organization_id, failure_report_id) WHERE failure_report_id IS NOT NULL;
