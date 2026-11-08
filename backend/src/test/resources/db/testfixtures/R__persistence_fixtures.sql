-- Test-only tables for BaseEntityPersistenceIT. They also show the column convention for entity base classes.

-- Edited record (VersionedEntity)
CREATE TABLE IF NOT EXISTS test_sample_record (
    id         uuid         PRIMARY KEY,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    version    bigint       NOT NULL DEFAULT 0,
    name       varchar(100) NOT NULL
);

-- Append-only record (BaseEntity)
CREATE TABLE IF NOT EXISTS test_sample_event (
    id         uuid         PRIMARY KEY,
    created_at timestamptz  NOT NULL,
    message    varchar(100) NOT NULL
);
