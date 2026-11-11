-- Scheduled job locks (ShedLock, NFR-05, sub-task 01.3.2): every scheduled job runs on only one instance at a time.
-- One row per job name. DDL as documented by ShedLock for PostgreSQL. The lock provider runs with usingDbTime(),
-- so lock_until and locked_at hold UTC times from the database clock (timezone('utc', CURRENT_TIMESTAMP)), and
-- servers with different clocks agree on when a lock ends.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
);
