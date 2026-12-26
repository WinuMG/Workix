-- Hour-meter readings (US-04.3, FR-02a): there are no sensors, so people read the meter and type in what it shows.
-- Append-only: a reading is never changed, and the newest one is copied to equipment.current_meter_reading.
CREATE TABLE meter_reading (
    id              uuid          PRIMARY KEY,
    created_at      timestamptz   NOT NULL,
    organization_id uuid          NOT NULL,
    equipment_id    uuid          NOT NULL REFERENCES equipment (id),
    -- When the meter was read, which can be before it was typed in.
    read_at         timestamptz   NOT NULL,
    -- What the meter showed.
    reading         numeric(12,1) NOT NULL,
    -- Hours the equipment ran according to all its meters. It keeps counting when a meter is replaced, so the
    -- difference between two readings is always the hours in between.
    running_hours   numeric(14,1) NOT NULL,
    -- The first reading of a new meter; only then may the reading be lower than the one before.
    meter_replaced  boolean       NOT NULL DEFAULT false,
    note            varchar(500),
    -- Empty for the readings below, which come from the equipment record.
    recorded_by     uuid          REFERENCES app_user (id),
    CONSTRAINT ck_meter_reading_reading CHECK (reading >= 0),
    CONSTRAINT ck_meter_reading_running_hours CHECK (running_hours >= 0),
    -- Readings of one piece of equipment are in a strict order.
    CONSTRAINT uk_meter_reading_organization_equipment_read_at UNIQUE (organization_id, equipment_id, read_at)
);

-- Equipment registered with a meter reading before this table existed: that reading becomes its first one.
INSERT INTO meter_reading (id, created_at, organization_id, equipment_id, read_at, reading, running_hours, note)
SELECT gen_random_uuid(), e.created_at, e.organization_id, e.id, e.created_at, e.current_meter_reading,
       e.current_meter_reading, 'Reading when the equipment was registered'
FROM equipment e
WHERE e.current_meter_reading IS NOT NULL;
