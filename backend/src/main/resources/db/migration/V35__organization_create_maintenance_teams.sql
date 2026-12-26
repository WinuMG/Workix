-- Maintenance teams and the people in them, and the department each employee works in (US-03.3, specification FR-01).
-- Memberships are periods: leaving one fills in left_at and joining again adds a new row, so it stays known who was
-- where and when.

CREATE TABLE maintenance_team (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    name            varchar(100) NOT NULL,
    description     varchar(500),
    -- Never deleted, because its history refers to it; deactivated instead.
    active          boolean      NOT NULL DEFAULT true
);

CREATE UNIQUE INDEX uk_maintenance_team_organization_name ON maintenance_team (organization_id, lower(name));

CREATE TABLE team_member (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0,
    organization_id uuid        NOT NULL,
    team_id         uuid        NOT NULL REFERENCES maintenance_team (id),
    user_id         uuid        NOT NULL REFERENCES app_user (id),
    joined_at       timestamptz NOT NULL,
    added_by        uuid        REFERENCES app_user (id),
    -- Empty while the person is in the team.
    left_at         timestamptz,
    removed_by      uuid        REFERENCES app_user (id),
    CONSTRAINT ck_team_member_period CHECK (left_at IS NULL OR left_at >= joined_at),
    CONSTRAINT ck_team_member_removed_by CHECK (left_at IS NOT NULL OR removed_by IS NULL)
);

-- Someone can be in several teams, but only once in each at a time.
CREATE UNIQUE INDEX uk_team_member_current ON team_member (organization_id, team_id, user_id) WHERE left_at IS NULL;
CREATE INDEX ix_team_member_team ON team_member (organization_id, team_id, joined_at);
CREATE INDEX ix_team_member_user ON team_member (organization_id, user_id, joined_at);

CREATE TABLE department_member (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0,
    organization_id uuid        NOT NULL,
    department_id   uuid        NOT NULL REFERENCES department (id),
    user_id         uuid        NOT NULL REFERENCES app_user (id),
    joined_at       timestamptz NOT NULL,
    added_by        uuid        REFERENCES app_user (id),
    left_at         timestamptz,
    removed_by      uuid        REFERENCES app_user (id),
    CONSTRAINT ck_department_member_period CHECK (left_at IS NULL OR left_at >= joined_at),
    CONSTRAINT ck_department_member_removed_by CHECK (left_at IS NOT NULL OR removed_by IS NULL)
);

-- An employee works in one department at a time.
CREATE UNIQUE INDEX uk_department_member_current ON department_member (organization_id, user_id) WHERE left_at IS NULL;
CREATE INDEX ix_department_member_department ON department_member (organization_id, department_id, joined_at);
CREATE INDEX ix_department_member_user ON department_member (organization_id, user_id, joined_at);
