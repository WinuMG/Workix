-- US-06.3: a failure report's status follows its corrective work order. Reports made before this stayed REPORTED
-- whatever happened to their work order; this brings them to the status they would have reached.
-- Severity or safety risk 4 and up requires an investigation (FR-05). None is recorded yet, so those stay RESOLVED.

UPDATE failure_report AS report
SET status     = CASE
                     WHEN repair.status IN ('IN_PROGRESS', 'ON_HOLD') THEN 'IN_REPAIR'
                     WHEN repair.status = 'CLOSED' AND report.severity < 4 AND report.safety_risk < 4 THEN 'CLOSED'
                     ELSE 'RESOLVED'
                 END,
    updated_at = now(),
    version    = report.version + 1
FROM work_order AS repair
WHERE repair.id = report.work_order_id
  AND repair.organization_id = report.organization_id
  AND repair.status IN ('IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CLOSED')
  AND report.status = 'REPORTED';
