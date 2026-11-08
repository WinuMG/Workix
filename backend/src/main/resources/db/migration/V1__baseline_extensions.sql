-- Baseline: database extensions required by the schema.
--
-- btree_gist lets an EXCLUDE constraint combine equality on equipment_id with range overlap on the downtime
-- period ("no overlapping downtime", section 10.3). It is a trusted extension (PostgreSQL 13+), so the
-- database owner can create it without superuser rights, including on Amazon RDS.
CREATE EXTENSION IF NOT EXISTS btree_gist;
