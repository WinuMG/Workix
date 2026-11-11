-- Test-only organization-owned tables for the tenant mechanics tests and the tenant-isolation suite's fixture
-- endpoints (com.workix.testsupport.tenant). They follow the multi-tenancy convention of specification 8.4.

-- Edited record (OrganizationOwnedEntity)
CREATE TABLE IF NOT EXISTS test_tenant_record (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    name            varchar(100) NOT NULL,
    status          varchar(20)  NOT NULL,
    CONSTRAINT ck_test_tenant_record_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT uk_test_tenant_record_name UNIQUE (organization_id, name)
);

-- Append-only record (OrganizationOwnedRecord)
CREATE TABLE IF NOT EXISTS test_tenant_note (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    organization_id uuid         NOT NULL,
    message         varchar(100) NOT NULL
);

CREATE INDEX IF NOT EXISTS ix_test_tenant_note_organization ON test_tenant_note (organization_id, created_at);
