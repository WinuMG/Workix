-- Identity: users, roles, permissions, their links, and login refresh tokens (US-02.1, US-02.2).
--
-- Roles are bundles of permissions. The backend only ever checks permissions, never role names, so an
-- administrator can change what a role may do by editing role_permission rows, without code changes.

-- Every permission the system knows. The codes match com.workix.identity.Permission (a test keeps them equal).
CREATE TABLE permission (
    code        varchar(64)  PRIMARY KEY,
    description varchar(255) NOT NULL
);

-- The six standard roles are shared by every organization.
CREATE TABLE role (
    id          uuid         PRIMARY KEY,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    version     bigint       NOT NULL DEFAULT 0,
    code        varchar(64)  NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(255) NOT NULL,
    CONSTRAINT uk_role_code UNIQUE (code)
);

CREATE TABLE role_permission (
    role_id         uuid        NOT NULL REFERENCES role (id) ON DELETE CASCADE,
    permission_code varchar(64) NOT NULL REFERENCES permission (code),
    PRIMARY KEY (role_id, permission_code)
);

-- A user belongs to exactly one organization. Email addresses are stored in lower case and are unique
-- across the whole system, because users log in with email and password only.
CREATE TABLE app_user (
    id                    uuid         PRIMARY KEY,
    created_at            timestamptz  NOT NULL,
    updated_at            timestamptz  NOT NULL,
    version               bigint       NOT NULL DEFAULT 0,
    organization_id       uuid         NOT NULL,
    email                 varchar(254) NOT NULL,
    password_hash         varchar(255) NOT NULL,
    full_name             varchar(200) NOT NULL,
    enabled               boolean      NOT NULL DEFAULT true,
    failed_login_attempts integer      NOT NULL DEFAULT 0,
    locked_until          timestamptz,
    last_login_at         timestamptz,
    CONSTRAINT uk_app_user_email UNIQUE (email),
    CONSTRAINT ck_app_user_email_lower_case CHECK (email = lower(email)),
    CONSTRAINT ck_app_user_failed_login_attempts CHECK (failed_login_attempts >= 0)
);

CREATE INDEX ix_app_user_organization ON app_user (organization_id, full_name);

CREATE TABLE user_role (
    user_id uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role_id uuid NOT NULL REFERENCES role (id),
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX ix_user_role_role ON user_role (role_id);

-- Refresh tokens. Only a SHA-256 hash of the token is stored, so a database leak does not leak sessions.
-- Every refresh replaces the token with a new one in the same family; presenting a token that was already
-- replaced means it was stolen or copied, and the whole family is revoked.
CREATE TABLE refresh_token (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0,
    organization_id uuid        NOT NULL,
    user_id         uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    family_id       uuid        NOT NULL,
    token_hash      varchar(64) NOT NULL,
    expires_at      timestamptz NOT NULL,
    used_at         timestamptz,
    revoked_at      timestamptz,
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash)
);

CREATE INDEX ix_refresh_token_organization_user ON refresh_token (organization_id, user_id);
CREATE INDEX ix_refresh_token_family ON refresh_token (family_id);
