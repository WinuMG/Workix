-- Fishbone analysis (US-10.5): the possible causes of an investigation under the six headings, each confirmed or ruled
-- out once it was checked. Separate from the 5 Whys chain (investigation_why); one investigation can use both.

CREATE TABLE investigation_cause (
    id                uuid           PRIMARY KEY,
    created_at        timestamptz    NOT NULL,
    updated_at        timestamptz    NOT NULL,
    version           bigint         NOT NULL DEFAULT 0,
    organization_id   uuid           NOT NULL,
    investigation_id  uuid           NOT NULL REFERENCES investigation (id),
    -- The 6M headings, the same as investigation.root_cause_category.
    heading           varchar(20)    NOT NULL,
    description       varchar(500)   NOT NULL,
    status            varchar(20)    NOT NULL DEFAULT 'POSSIBLE',
    -- What the check showed.
    review_note       varchar(1000),
    reviewed_at       timestamptz,
    reviewed_by       uuid           REFERENCES app_user (id),
    created_by        uuid           NOT NULL REFERENCES app_user (id),
    CONSTRAINT ck_investigation_cause_heading CHECK (heading IN (
        'MACHINE', 'METHOD', 'MATERIAL', 'MAN', 'MEASUREMENT', 'ENVIRONMENT')),
    CONSTRAINT ck_investigation_cause_status CHECK (status IN ('POSSIBLE', 'CONFIRMED', 'RULED_OUT')),
    -- Confirmed and ruled out causes say who checked them and when; a possible cause was not checked yet.
    CONSTRAINT ck_investigation_cause_reviewed CHECK ((status = 'POSSIBLE') = (reviewed_at IS NULL)
        AND (reviewed_at IS NULL) = (reviewed_by IS NULL)
        AND (status <> 'POSSIBLE' OR review_note IS NULL))
);

CREATE INDEX ix_investigation_cause_organization_investigation
    ON investigation_cause (organization_id, investigation_id, created_at);
