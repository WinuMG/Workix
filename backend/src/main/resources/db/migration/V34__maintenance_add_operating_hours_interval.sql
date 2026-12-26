-- Preventive schedules by operating hours (US-08.3, FR-03): next due at the meter reading recorded at the last
-- completion plus the interval. next_due_date stays filled: for these schedules it is the expected day, projected from
-- the average daily usage, so lead time, one open order and overdue work as for calendar schedules.
ALTER TABLE maintenance_schedule
    -- Counted in meter_reading.running_hours, so a replaced meter does not move the due point.
    ADD COLUMN next_due_hours       numeric(14,1),
    ADD COLUMN last_completed_hours numeric(14,1);

ALTER TABLE maintenance_schedule DROP CONSTRAINT ck_maintenance_schedule_interval_unit;
ALTER TABLE maintenance_schedule ADD CONSTRAINT ck_maintenance_schedule_interval_unit
    CHECK (interval_unit IN ('DAYS', 'WEEKS', 'MONTHS', 'HOURS'));

ALTER TABLE maintenance_schedule DROP CONSTRAINT ck_maintenance_schedule_interval_value;
ALTER TABLE maintenance_schedule ADD CONSTRAINT ck_maintenance_schedule_interval_value
    CHECK (interval_value BETWEEN 1 AND CASE WHEN interval_unit = 'HOURS' THEN 99999 ELSE 999 END);

ALTER TABLE maintenance_schedule ADD CONSTRAINT ck_maintenance_schedule_next_due_hours
    CHECK ((interval_unit = 'HOURS') = (next_due_hours IS NOT NULL) AND next_due_hours >= 0);

-- Counted from the last completion only (FR-03).
ALTER TABLE maintenance_schedule ADD CONSTRAINT ck_maintenance_schedule_hours_floating
    CHECK (interval_unit <> 'HOURS' OR due_basis = 'FLOATING');
