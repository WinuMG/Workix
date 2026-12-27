-- Investigations opened from an accepted recommendation (US-13.3): about a piece of equipment that fails more often,
-- takes longer to repair or costs too much, not about one breakdown. They cover no failure report and have no failure
-- category; the subject says what is investigated instead.
ALTER TABLE investigation
    ALTER COLUMN failure_report_id DROP NOT NULL,
    ALTER COLUMN category DROP NOT NULL,
    ADD COLUMN subject varchar(200),
    -- No foreign key: recommendations belong to another module.
    ADD COLUMN recommendation_id uuid,
    DROP CONSTRAINT ck_investigation_trigger,
    ADD CONSTRAINT ck_investigation_trigger
        CHECK (trigger IN ('SEVERITY', 'REPEAT_FAILURE', 'MANUAL', 'RECOMMENDATION')),
    ADD CONSTRAINT ck_investigation_subject CHECK (
        CASE WHEN trigger = 'RECOMMENDATION'
             THEN failure_report_id IS NULL AND category IS NULL AND subject IS NOT NULL
                  AND recommendation_id IS NOT NULL
             ELSE failure_report_id IS NOT NULL AND category IS NOT NULL AND subject IS NULL
                  AND recommendation_id IS NULL
        END);
