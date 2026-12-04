-- Downtime events (US-06.2). Recording downtime is a capability of its own: production supervisors report
-- production interruptions (specification 5.1) without running failure investigations, and the maintenance manager
-- keeps the downtime record complete. See docs/access-matrix.md.

INSERT INTO permission (code, description) VALUES
    ('DOWNTIME_READ',   'View equipment downtime'),
    ('DOWNTIME_MANAGE', 'Record, close, split and correct equipment downtime');

-- The template new organizations copy.
INSERT INTO standard_role_permission (role_code, permission_code) VALUES
    ('FACTORY_MANAGER',        'DOWNTIME_READ'),
    ('MAINTENANCE_MANAGER',    'DOWNTIME_READ'),
    ('MAINTENANCE_MANAGER',    'DOWNTIME_MANAGE'),
    ('MAINTENANCE_TECHNICIAN', 'DOWNTIME_READ'),
    ('PRODUCTION_SUPERVISOR',  'DOWNTIME_READ'),
    ('PRODUCTION_SUPERVISOR',  'DOWNTIME_MANAGE');

-- Organizations that already exist get the new capability on their standard roles too: it is new, so no
-- administrator can have chosen to leave it out.
INSERT INTO role_permission (role_id, permission_code)
SELECT r.id, sp.permission_code
FROM role r
JOIN standard_role_permission sp ON sp.role_code = r.code
WHERE r.standard AND sp.permission_code IN ('DOWNTIME_READ', 'DOWNTIME_MANAGE');
