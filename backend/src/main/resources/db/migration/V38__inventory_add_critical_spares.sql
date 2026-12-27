-- Critical spares (FR-08): parts production waits for when they are missing. The rule CRITICAL_STOCK_LOW (US-13.1)
-- watches only these.

ALTER TABLE spare_part ADD COLUMN critical boolean NOT NULL DEFAULT false;

CREATE INDEX ix_spare_part_organization_critical ON spare_part (organization_id) WHERE critical AND active;
