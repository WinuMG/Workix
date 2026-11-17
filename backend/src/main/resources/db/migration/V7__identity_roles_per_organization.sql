-- Identity: every organization gets its own roles (US-03.4).
--
-- Until now the six standard roles were shared by all organizations, so an administrator changing a role would
-- have changed it for everyone. Now:
--   * standard_role / standard_role_permission hold the six standard roles of specification 5.1/5.2 as a
--     template. They are global and only change through migrations (docs/access-matrix.md).
--   * role / role_permission are organization-owned. Registering an organization copies the template into it;
--     its administrators can then edit those roles and create their own.

CREATE TABLE standard_role (
    code        varchar(64)  PRIMARY KEY,
    name        varchar(100) NOT NULL,
    description varchar(255) NOT NULL
);

CREATE TABLE standard_role_permission (
    role_code       varchar(64) NOT NULL REFERENCES standard_role (code) ON DELETE CASCADE,
    permission_code varchar(64) NOT NULL REFERENCES permission (code),
    PRIMARY KEY (role_code, permission_code)
);

INSERT INTO standard_role (code, name, description)
SELECT code, name, description FROM role;

INSERT INTO standard_role_permission (role_code, permission_code)
SELECT r.code, rp.permission_code FROM role r JOIN role_permission rp ON rp.role_id = r.id;

-- Every organization sees organization structure and settings (departments, locations, time zone, currency):
-- equipment, work order and report screens all need them.
INSERT INTO permission (code, description) VALUES
    ('ORGANIZATION_READ', 'View organization structure and settings');

INSERT INTO standard_role_permission (role_code, permission_code)
SELECT code, 'ORGANIZATION_READ' FROM standard_role;

-- Roles become organization-owned. "standard" marks the six copied from the template: they can be edited but not
-- deleted, so every organization always has them.
ALTER TABLE role ADD COLUMN organization_id uuid;
ALTER TABLE role ADD COLUMN standard boolean NOT NULL DEFAULT false;
-- Codes were unique system-wide; from now on only within an organization (uk_role_organization_code below).
ALTER TABLE role DROP CONSTRAINT uk_role_code;

-- Existing organizations (they only exist as the organization_id of their users) get their own copy of the
-- standard roles, and their users are moved onto it.
INSERT INTO role (id, created_at, updated_at, version, organization_id, code, name, description, standard)
SELECT gen_random_uuid(), now(), now(), 0, o.organization_id, s.code, s.name, s.description, true
FROM standard_role s CROSS JOIN (SELECT DISTINCT organization_id FROM app_user) o;

INSERT INTO role_permission (role_id, permission_code)
SELECT r.id, sp.permission_code
FROM role r JOIN standard_role_permission sp ON sp.role_code = r.code
WHERE r.organization_id IS NOT NULL;

UPDATE user_role ur
SET role_id = own.id
FROM role shared, app_user u, role own
WHERE ur.role_id = shared.id AND shared.organization_id IS NULL
  AND u.id = ur.user_id
  AND own.organization_id = u.organization_id AND own.code = shared.code;

DELETE FROM role WHERE organization_id IS NULL;

ALTER TABLE role ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE role ADD CONSTRAINT uk_role_organization_code UNIQUE (organization_id, code);
ALTER TABLE role ADD CONSTRAINT ck_role_code CHECK (code ~ '^[A-Z][A-Z0-9_]*$');
CREATE UNIQUE INDEX uk_role_organization_name ON role (organization_id, lower(name));
