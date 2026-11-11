-- Event Publication Registry (transactional outbox, specification 8.3, sub-task 01.3.1). Spring Modulith stores
-- every module event here, in the same transaction as the business change, one row per listener, and marks the
-- row completed when that listener has succeeded. Rows that are not completed are re-sent by EventRetryJob.
--
-- Copied unchanged from spring-modulith-events-jdbc 2.1.2,
-- org/springframework/modulith/events/jdbc/schemas/v2/schema-postgresql.sql (the default "v2" structure).
-- Modulith's own schema initialization is turned off; Flyway owns the schema. When upgrading Spring Modulith,
-- compare this with the new version's file and add a migration for any change.
--
-- Completion mode is UPDATE (completed rows stay, with completion_date set) and EventRetryJob deletes completed
-- rows after workix.events.retention, so the archive table is not needed.
CREATE TABLE IF NOT EXISTS event_publication
(
  id                     UUID NOT NULL,
  listener_id            TEXT NOT NULL,
  event_type             TEXT NOT NULL,
  serialized_event       TEXT NOT NULL,
  publication_date       TIMESTAMP WITH TIME ZONE NOT NULL,
  completion_date        TIMESTAMP WITH TIME ZONE,
  status                 TEXT,
  completion_attempts    INT,
  last_resubmission_date TIMESTAMP WITH TIME ZONE,
  PRIMARY KEY (id)
);
CREATE INDEX IF NOT EXISTS event_publication_serialized_event_hash_idx ON event_publication USING hash(serialized_event);
CREATE INDEX IF NOT EXISTS event_publication_by_completion_date_idx ON event_publication (completion_date);
