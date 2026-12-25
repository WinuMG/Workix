-- The reliability figures and the management dashboard (US-12.1, US-12.2) read whole reporting periods of one
-- organization: the breakdowns that happened and the work that was completed in it.

CREATE INDEX ix_failure_report_organization_failed_at
    ON failure_report (organization_id, failed_at) WHERE equipment_stopped;
CREATE INDEX ix_work_order_organization_completed_at
    ON work_order (organization_id, completed_at) WHERE completed_at IS NOT NULL;
