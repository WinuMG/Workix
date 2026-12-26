-- Append-only audit trail (US-14.1, sub-task 14.1.1, specification 8.6): who did what, when, from where, with the
-- values before and after. Rows are only ever added and read.
CREATE TABLE audit_log (
    id              uuid         PRIMARY KEY,
    -- When it happened (the application clock).
    created_at      timestamptz  NOT NULL,
    organization_id uuid         NOT NULL,
    -- The module event the entry was written from; one entry per event.
    event_id        uuid         NOT NULL,
    -- The user who did it; empty for the system (scheduled jobs, automatic recalculations).
    actor_id        uuid,
    entity_type     varchar(50)  NOT NULL,
    entity_id       uuid         NOT NULL,
    action          varchar(50)  NOT NULL,
    -- Changed fields: {"field": {"before": ..., "after": ...}}.
    changes         jsonb        NOT NULL DEFAULT '{}'::jsonb,
    -- Context that is not a change, for example the reason given.
    details         jsonb        NOT NULL DEFAULT '{}'::jsonb,
    -- Where the request came from; empty when there was no request.
    ip_address      varchar(45),
    request_id      varchar(100),
    CONSTRAINT ck_audit_log_changes CHECK (jsonb_typeof(changes) = 'object'),
    CONSTRAINT ck_audit_log_details CHECK (jsonb_typeof(details) = 'object')
);

CREATE UNIQUE INDEX uk_audit_log_organization_event ON audit_log (organization_id, event_id);
CREATE INDEX ix_audit_log_organization_created ON audit_log (organization_id, created_at DESC, id DESC);
CREATE INDEX ix_audit_log_organization_entity ON audit_log (organization_id, entity_type, entity_id, created_at DESC);
CREATE INDEX ix_audit_log_organization_actor ON audit_log (organization_id, actor_id, created_at DESC);

-- Entries can never be changed or removed, not even by the table's owner: the triggers refuse UPDATE, DELETE and
-- TRUNCATE for every database user.
CREATE FUNCTION audit_log_refuse_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER tr_audit_log_append_only
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_refuse_change();

CREATE TRIGGER tr_audit_log_no_truncate
    BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION audit_log_refuse_change();

-- The application's database user may only add and read entries. It owns the table (Flyway created it), so the
-- other rights are taken away from it explicitly. A separate application role, when the deployment uses one, gets
-- the same two rights.
REVOKE ALL ON audit_log FROM PUBLIC;
REVOKE UPDATE, DELETE, TRUNCATE ON audit_log FROM CURRENT_USER;
GRANT SELECT, INSERT ON audit_log TO CURRENT_USER;
DO
$$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'workix_app') THEN
        REVOKE ALL ON audit_log FROM workix_app;
        GRANT SELECT, INSERT ON audit_log TO workix_app;
    END IF;
END;
$$;
