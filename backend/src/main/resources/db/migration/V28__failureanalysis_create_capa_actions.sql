-- Corrective and preventive actions (CAPA, US-10.4): what is done about an investigation's root cause, by whom and by
-- when. An action moves OPEN, IN_PROGRESS, DONE, VERIFIED; when verification shows it did not work it goes back to
-- OPEN and its investigation is reopened.

CREATE TABLE capa_action (
    id                 uuid           PRIMARY KEY,
    created_at         timestamptz    NOT NULL,
    updated_at         timestamptz    NOT NULL,
    version            bigint         NOT NULL DEFAULT 0,
    organization_id    uuid           NOT NULL,
    investigation_id   uuid           NOT NULL REFERENCES investigation (id),
    -- CORRECTIVE removes the cause of this failure; PREVENTIVE keeps it from happening again or elsewhere.
    type               varchar(20)    NOT NULL,
    description        varchar(1000)  NOT NULL,
    owner_id           uuid           NOT NULL REFERENCES app_user (id),
    due_date           date           NOT NULL,
    status             varchar(20)    NOT NULL DEFAULT 'OPEN',
    started_at         timestamptz,
    done_at            timestamptz,
    done_by            uuid           REFERENCES app_user (id),
    done_note          varchar(1000),
    verified_at        timestamptz,
    verified_by        uuid           REFERENCES app_user (id),
    -- The last verification, also one that found the action did not work.
    verification_note  varchar(1000),
    -- How often verification found it did not work.
    ineffective_count  integer        NOT NULL DEFAULT 0,
    created_by         uuid           NOT NULL REFERENCES app_user (id),
    CONSTRAINT ck_capa_action_type CHECK (type IN ('CORRECTIVE', 'PREVENTIVE')),
    CONSTRAINT ck_capa_action_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'DONE', 'VERIFIED')),
    CONSTRAINT ck_capa_action_done CHECK ((status IN ('DONE', 'VERIFIED')) = (done_at IS NOT NULL)
        AND (done_at IS NULL) = (done_by IS NULL)),
    CONSTRAINT ck_capa_action_verified CHECK ((status = 'VERIFIED') = (verified_at IS NOT NULL)
        AND (verified_at IS NULL) = (verified_by IS NULL)),
    CONSTRAINT ck_capa_action_ineffective_count CHECK (ineffective_count >= 0)
);

CREATE INDEX ix_capa_action_organization_investigation ON capa_action (organization_id, investigation_id);
CREATE INDEX ix_capa_action_organization_owner ON capa_action (organization_id, owner_id, status);
CREATE INDEX ix_capa_action_organization_status_due ON capa_action (organization_id, status, due_date);
